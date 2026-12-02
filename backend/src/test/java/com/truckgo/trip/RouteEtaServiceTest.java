package com.truckgo.trip;

import com.truckgo.pricing.route.RouteDistanceResult;
import com.truckgo.pricing.route.RouteDistanceService;
import com.truckgo.trip.dto.TripDtos.EtaView;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RouteEtaServiceTest {
    private final Instant t0 = Instant.parse("2026-12-01T03:00:00Z");
    private final AtomicReference<Instant> now = new AtomicReference<>(t0);
    private final Clock clock = new Clock() {
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now.get(); }
    };
    private final RouteDistanceService provider = mock(RouteDistanceService.class);

    @Test void usesRoadRouteAndReusesItNearby() {
        when(provider.name()).thenReturn("osrm");
        when(provider.calculateDistance(anyList())).thenReturn(RouteDistanceResult.of(new BigDecimal("52.30"), 70, "osrm", null));
        RouteEtaService routes = new RouteEtaService(provider, clock, 500, Duration.ofMinutes(3));
        EtaEstimator eta = new EtaEstimator(40, 1.3);
        eta.setRoutes(routes);

        EtaView first = eta.estimate("stop-1", new BigDecimal("21.0"), new BigDecimal("105.8"), t0, new BigDecimal("21.36"), new BigDecimal("105.8"));
        assertThat(first.distanceKm()).isEqualByComparingTo("52.3");
        assertThat(first.estimatedArrival()).isEqualTo(t0.plus(Duration.ofMinutes(70)));
        assertThat(first.basis()).contains("tuyến đường thực tế");

        now.set(t0.plusSeconds(60));   // moved ~100 m a minute later: no new provider call, one minute less to go
        EtaView second = eta.estimate("stop-1", new BigDecimal("21.0009"), new BigDecimal("105.8"), t0.plusSeconds(60), new BigDecimal("21.36"), new BigDecimal("105.8"));
        assertThat(second.estimatedArrival()).isEqualTo(t0.plusSeconds(60).plus(Duration.ofMinutes(69)));
        verify(provider, times(1)).calculateDistance(anyList());
    }

    @Test void fallsBackToStraightLineWhenProviderCannotAnswer() {
        when(provider.name()).thenReturn("osrm");
        when(provider.calculateDistance(anyList())).thenReturn(RouteDistanceResult.unavailable("osrm", "ROUTE_NOT_FOUND", "x"));
        EtaEstimator eta = new EtaEstimator(40, 1.0);
        eta.setRoutes(new RouteEtaService(provider, clock, 500, Duration.ofMinutes(3)));
        EtaView view = eta.estimate("stop-2", new BigDecimal("21.0"), new BigDecimal("105.8"), t0, new BigDecimal("21.36"), new BigDecimal("105.8"));
        assertThat(view.basis()).contains("chim bay");
        assertThat(view.distanceKm().doubleValue()).isBetween(39.0, 41.0);
    }
}
