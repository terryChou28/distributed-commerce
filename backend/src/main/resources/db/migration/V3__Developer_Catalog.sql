-- Extend the demonstration catalog without changing existing stock, IDs or orders.
INSERT INTO commerce_product (name, description, price_cents, stock) VALUES
    ('Wireless Mouse', 'Compact ergonomic wireless mouse for coding and everyday work', 4900, 25),
    ('Laptop Stand', 'Aluminum stand raises your laptop for a comfortable desk setup', 3900, 20),
    ('USB-C Hub', 'Multiport adapter for connecting a monitor, keyboard and accessories', 5900, 15);
