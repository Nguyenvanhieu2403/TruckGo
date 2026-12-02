package com.truckgo.shipment;

/** GOODS_PHOTO is added by the customer on a draft; the others are proof photos taken by the assigned driver. */
public enum AttachmentFileType {
    GOODS_PHOTO, PICKUP_PHOTO, DELIVERY_PHOTO, INCIDENT_PHOTO, FAILED_DELIVERY_PHOTO, RETURN_PHOTO,
    /** Image sent in the order chat (shown only in the chat). */
    CHAT_IMAGE,
    /** Evidence attached by the customer to a dispute. */
    DISPUTE_PHOTO;

    public static final java.util.Set<AttachmentFileType> TRIP_PHOTOS =
            java.util.EnumSet.of(PICKUP_PHOTO, DELIVERY_PHOTO, INCIDENT_PHOTO, FAILED_DELIVERY_PHOTO, RETURN_PHOTO);

    public boolean isTripPhoto() { return TRIP_PHOTOS.contains(this); }
}
