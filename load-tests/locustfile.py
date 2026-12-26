"""Local-only benchmark. Catalog-only by default; optional checkout consumes stock."""
import os
import uuid
from locust import HttpUser, task, between

TOKEN = os.getenv("LOAD_TOKEN", "")
PRODUCT = int(os.getenv("LOAD_PRODUCT_ID", "1"))

class Shopper(HttpUser):
    wait_time = between(0.1, 0.5)

    @task(10)
    def catalog(self):
        self.client.get("/api/v1/products", name="GET catalog")

    @task(3)
    def stock(self):
        self.client.get(f"/api/v1/products/{PRODUCT}/stock", name="GET stock")

    @task(1)
    def checkout(self):
        if not TOKEN:
            return
        key = str(uuid.uuid4())
        headers = {"Authorization": "Bearer " + TOKEN, "Idempotency-Key": key}
        payload = {"items": [{"productId": PRODUCT, "quantity": 1}]}
        with self.client.post("/api/v1/orders", json=payload, headers=headers,
                              name="POST order", catch_response=True) as response:
            if response.status_code == 409:
                response.success()  # Expected rejection after inventory runs out.
            elif response.status_code != 201:
                response.failure(f"Unexpected status {response.status_code}")
            else:
                order_id = response.json()["id"]
                with self.client.post("/api/v1/orders", json=payload, headers=headers,
                                      name="POST retry", catch_response=True) as retry:
                    if retry.status_code != 200 or retry.json()["id"] != order_id:
                        retry.failure("Retry did not return the original order")
