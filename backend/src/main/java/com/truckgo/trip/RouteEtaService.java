package com.truckgo.trip;

import com.truckgo.pricing.route.RouteDistanceResult;
import com.truckgo.pricing.route.RouteDistanceService;
import com.truckgo.shipment.ShipmentStop;
import com.truckgo.shipment.StopType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Road distance and driving time from a vehicle's position to the stop it is heading to, through the configured
 * route provider (Google / Mapbox / OSRM, with the provider's Redis cache and quota). To keep provider calls low, the
 * last answer per target is reused while the vehicle stays within app.tracking.eta-reroute-meters of where it was
 * computed and for at most app.tracking.eta-refresh; the remaining time is then reduced by the time elapsed.
 * Empty when no provider is configured or it cannot answer — the caller falls back to the straight-line estimate.
 */
@Component
public class RouteEtaService {
    private static final Logger log = LoggerFactory.getLogger(RouteEtaService.class);

    public record Route(BigDecimal distanceKm, Duration duration, String provider) { }
    private record Cached(double lat, double lon, Instant at, Route route) { }

    private final RouteDistanceService routes;
    private final Clock clock;
    private final double rerouteMeters;
    private final Duration refresh;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    public RouteEtaService(RouteDistanceService routes, Clock clock, @Value("${app.tracking.eta-reroute-meters:500}") double rerouteMeters,
                           @Value("${app.tracking.eta-refresh:3m}") Duration refresh) {
        this.routes = routes;
        this.clock = clock;
        this.rerouteMeters = rerouteMeters;
        this.refresh = refresh;
    }

    public boolean enabled() { return !"manual".equalsIgnoreCase(routes.name()) && !routes.getClass().getSimpleName().startsWith("Manual"); }

    public Optional<Route> route(String targetKey, BigDecimal fromLat, BigDecimal fromLon, BigDecimal toLat, BigDecimal toLon) {
        if (!enabled() || fromLat == null || fromLon == null || toLat == null || toLon == null) return Optional.empty();
        Instant now = clock.instant();
        Cached hit = cache.get(targetKey);
        if (hit != null && Duration.between(hit.at(), now).compareTo(refresh) < 0
                && EtaEstimator.haversineKm(hit.lat(), hit.lon(), fromLat.doubleValue(), fromLon.doubleValue()) * 1000 <= rerouteMeters) {
            Duration left = hit.route().duration().minus(Duration.between(hit.at(), now));
            return Optional.of(new Route(hit.route().distanceKm(), left.isNegative() ? Duration.ZERO : left, hit.route().provider()));
        }
        // ~11 m precision: enough for routing, and nearby fixes share the provider's cache entry.
        BigDecimal la = fromLat.setScale(4, RoundingMode.HALF_UP), lo = fromLon.setScale(4, RoundingMode.HALF_UP);
        RouteDistanceResult r;
        try {
            r = routes.calculateDistance(List.of(point(1, la, lo), point(2, toLat, toLon)));
        } catch (RuntimeException ex) {
            log.warn("ETA route lookup failed: {}", ex.getClass().getSimpleName());
            return Optional.empty();
        }
        if (!r.available() || r.distanceKm() == null || r.durationMinutes() == null) return Optional.empty();
        Route route = new Route(r.distanceKm(), Duration.ofMinutes(r.durationMinutes()), r.provider());
        if (cache.size() > 10_000) cache.clear();
        cache.put(targetKey, new Cached(fromLat.doubleValue(), fromLon.doubleValue(), now, route));
        return Optional.of(route);
    }

    private static ShipmentStop point(int seq, BigDecimal lat, BigDecimal lon) {
        String label = lat.toPlainString() + "," + lon.toPlainString();
        return new ShipmentStop(seq == 1 ? StopType.PICKUP : StopType.DELIVERY, seq, null, null, null, null, null, null, label, lat, lon, null);
    }
}
