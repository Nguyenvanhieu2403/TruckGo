package com.truckgo.trip;

import com.truckgo.trip.dto.TripDtos.EtaView;
import com.truckgo.trip.dto.TripDtos.StopProgressView;
import com.truckgo.trip.dto.TripDtos.TrackingState;
import com.truckgo.trip.dto.TripDtos.TrackingView;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;

/**
 * ETA for the stop the driver is heading to, from the latest live fix. Uses the real road route and driving time from
 * the configured route provider when there is one ({@link RouteEtaService}); otherwise, or when the provider cannot
 * answer, the great-circle distance times a road factor at an assumed average speed. The basis is always shown;
 * nothing is shown when the fix is offline or the stop has no coordinates.
 */
@Component
public class EtaEstimator {
    private static final double EARTH_RADIUS_KM = 6371.0;
    private final double averageSpeedKmh;
    private final double roadFactor;

    public EtaEstimator(@Value("${app.tracking.eta-average-speed-kmh:35}") double averageSpeedKmh,
                        @Value("${app.tracking.eta-road-factor:1.3}") double roadFactor) {
        this.averageSpeedKmh = averageSpeedKmh;
        this.roadFactor = roadFactor;
    }

    private RouteEtaService routes;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setRoutes(RouteEtaService routes) { this.routes = routes; }

    public EtaView estimate(TrackingView tracking, StopProgressView target) {
        if (tracking == null || target == null || tracking.latitude() == null || tracking.longitude() == null || tracking.recordedAt() == null) return null;
        if (tracking.state() != TrackingState.LIVE && tracking.state() != TrackingState.STALE) return null;
        return estimate(String.valueOf(target.stopId()), tracking.latitude(), tracking.longitude(), tracking.recordedAt(), target.latitude(), target.longitude());
    }

    /** ETA from a fix (taken at recordedAt) to a target; targetKey identifies the target (and vehicle) for route reuse. */
    public EtaView estimate(String targetKey, BigDecimal lat, BigDecimal lon, Instant recordedAt, BigDecimal targetLat, BigDecimal targetLon) {
        if (lat == null || lon == null || recordedAt == null || targetLat == null || targetLon == null) return null;
        if (routes != null) {
            var road = routes.route(targetKey, lat, lon, targetLat, targetLon);
            if (road.isPresent())
                return new EtaView(recordedAt.plus(road.get().duration()), road.get().distanceKm().setScale(1, RoundingMode.HALF_UP),
                        "Theo tuyến đường thực tế (" + road.get().provider() + ")");
        }
        if (averageSpeedKmh <= 0) return null;
        double km = haversineKm(lat.doubleValue(), lon.doubleValue(), targetLat.doubleValue(), targetLon.doubleValue()) * roadFactor;
        Instant at = recordedAt.plus(Duration.ofSeconds(Math.round(km / averageSpeedKmh * 3600)));
        String basis = "Ước tính: khoảng cách đường chim bay ×" + roadFactor + ", tốc độ trung bình " + Math.round(averageSpeedKmh) + " km/h";
        return new EtaView(at, BigDecimal.valueOf(km).setScale(1, RoundingMode.HALF_UP), basis);
    }

    static double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2) + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.min(1, Math.sqrt(a)));
    }
}
