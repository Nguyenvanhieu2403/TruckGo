package com.truckgo.trip;

import com.truckgo.trip.dto.TripDtos.EtaView;
import com.truckgo.trip.dto.TripDtos.StopProgressView;
import com.truckgo.trip.dto.TripDtos.TrackingState;
import com.truckgo.trip.dto.TripDtos.TrackingView;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class EtaEstimatorTest {
    @Test void haversineMatchesAKnownDistance() {
        // Hà Nội (Hoàn Kiếm) -> Hải Phòng (Nhà hát lớn) ≈ 94 km
        assertThat(EtaEstimator.haversineKm(21.0285, 105.8542, 20.8561, 106.6822)).isBetween(85.0, 100.0);
    }

    @Test void estimateUsesRoadFactorAndSpeedOnlyForFreshFixes() {
        EtaEstimator eta = new EtaEstimator(40, 1.0);
        Instant at = Instant.parse("2026-12-01T03:00:00Z");
        TrackingView live = Mockito.mock(TrackingView.class);
        Mockito.when(live.latitude()).thenReturn(new BigDecimal("21.0")); Mockito.when(live.longitude()).thenReturn(new BigDecimal("105.8"));
        Mockito.when(live.recordedAt()).thenReturn(at); Mockito.when(live.state()).thenReturn(TrackingState.LIVE);
        StopProgressView stop = Mockito.mock(StopProgressView.class);
        Mockito.when(stop.latitude()).thenReturn(new BigDecimal("21.36")); Mockito.when(stop.longitude()).thenReturn(new BigDecimal("105.8"));
        EtaView view = eta.estimate(live, stop);
        assertThat(view).isNotNull();
        assertThat(view.distanceKm().doubleValue()).isBetween(39.0, 41.0);
        assertThat(view.estimatedArrival()).isBetween(at.plusSeconds(3500), at.plusSeconds(3700));
        Mockito.when(live.state()).thenReturn(TrackingState.OFFLINE);
        assertThat(eta.estimate(live, stop)).isNull();
    }
}
