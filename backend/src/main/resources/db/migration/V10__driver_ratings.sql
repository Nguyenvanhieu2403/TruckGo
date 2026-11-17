-- Customers rate each driver who carried a completed order: 1-5 stars and an optional comment, once per order and
-- driver, within a window after completion (app.rating.window). Ratings are never edited or deleted by users.
CREATE TABLE driver_ratings (
    id          UUID PRIMARY KEY,
    shipment_id UUID         NOT NULL REFERENCES shipments (id),
    driver_id   UUID         NOT NULL REFERENCES driver_profiles (id),
    customer_id UUID         NOT NULL REFERENCES users (id),
    stars       INTEGER      NOT NULL,
    comment     VARCHAR(500),
    created_at  TIMESTAMPTZ  NOT NULL,
    CONSTRAINT chk_driver_ratings_stars CHECK (stars BETWEEN 1 AND 5),
    CONSTRAINT uq_driver_ratings_shipment_driver UNIQUE (shipment_id, driver_id)
);
CREATE INDEX idx_driver_ratings_driver ON driver_ratings (driver_id, created_at DESC);
