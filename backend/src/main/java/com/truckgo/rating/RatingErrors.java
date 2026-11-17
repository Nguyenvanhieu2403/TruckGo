package com.truckgo.rating;

/** Stable error codes returned as {@code data.code}. */
public final class RatingErrors {
    public static final String SHIPMENT_NOT_COMPLETED = "SHIPMENT_NOT_COMPLETED";
    public static final String DRIVER_NOT_ON_SHIPMENT = "DRIVER_NOT_ON_SHIPMENT";
    public static final String RATING_WINDOW_CLOSED = "RATING_WINDOW_CLOSED";
    public static final String ALREADY_RATED = "ALREADY_RATED";

    private RatingErrors() { }
}
