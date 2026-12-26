package com.amigoscode.commerce.messaging;

import com.amigoscode.commerce.repository.OutboxRepository;
import com.amigoscode.commerce.service.OrderService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;
import java.net.URI;
import java.time.Duration;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "commerce.sqs.enabled", havingValue = "true")
class OrderQueueConfig {
    @Bean(destroyMethod = "close")
    SqsClient sqsClient(@Value("${commerce.sqs.region:us-east-1}") String region,
                        @Value("${commerce.sqs.endpoint:}") String endpoint) {
        var builder = SqsClient.builder().region(Region.of(region))
                .overrideConfiguration(c -> c.apiCallTimeout(Duration.ofSeconds(15)));
        if (!endpoint.isBlank()) builder.endpointOverride(URI.create(endpoint))
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test")));
        // For AWS, default credential chain uses the EC2 IAM instance role.
        return builder.build();
    }
}

@Component
@ConditionalOnProperty(name = "commerce.sqs.enabled", havingValue = "true")
public class OrderQueue {
    private static final Logger log = LoggerFactory.getLogger(OrderQueue.class);
    private final OutboxRepository outbox;
    private final SqsClient sqs;
    private final OrderService orders;
    private final String queue;

    public OrderQueue(OutboxRepository outbox, SqsClient sqs, OrderService orders,
                      @Value("${commerce.sqs.queue-url}") String queue) {
        this.outbox = outbox;
        this.sqs = sqs;
        this.orders = orders;
        this.queue = queue;
    }

    @Scheduled(fixedDelay = 2000)
    public void publish() {
        for (String id : outbox.findUnpublishedOrderIds()) {
            try {
                sqs.sendMessage(r -> r.queueUrl(queue).messageBody(id));
                outbox.markPublished(id);
            } catch (Exception e) {
                log.warn("Outbox retry scheduled for {}", id, e);
                break;
            }
        }
    }

    @Scheduled(fixedDelay = 1000)
    public void consume() {
        try {
            for (var message : sqs.receiveMessage(r -> r.queueUrl(queue).waitTimeSeconds(2)
                    .maxNumberOfMessages(10).visibilityTimeout(30)).messages()) {
                try {
                    orders.fulfill(message.body());
                    sqs.deleteMessage(r -> r.queueUrl(queue).receiptHandle(message.receiptHandle()));
                } catch (Exception e) {
                    log.warn("Order delivery will retry", e);
                }
            }
        } catch (Exception e) {
            log.warn("Queue unavailable; retrying", e);
        }
    }
}
