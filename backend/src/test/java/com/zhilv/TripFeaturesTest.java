package com.zhilv;

import com.zhilv.common.BusinessException;
import com.zhilv.controller.AdminController;
import com.zhilv.entity.Trip;
import com.zhilv.repository.TripRepository;
import com.zhilv.service.TripService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class TripFeaturesTest {
    @Autowired TripRepository trips;
    @Autowired TripService service;
    @Autowired AdminController admin;

    @Test
    void favoriteIsPrivateAndSearchable() {
        Trip trip = new Trip();
        trip.setTitle("湖畔慢游");
        trip.setDestination("大理");
        trip.setUserId(-11L);
        trip.setSource("CHAT");
        trips.saveAndFlush(trip);
        assertThrows(BusinessException.class, () -> service.setFavorite(-12L, trip.getId(), true));
        assertFalse(trip.isFavorite());
        assertTrue(service.setFavorite(-11L, trip.getId(), true));
        trips.flush();
        assertEquals(1, service.pageByUser(-11L, 0, 1, true, "CHAT", "湖畔").getTotalElements());
        assertTrue(service.pageByUser(-11L, 0, 1, true, "FORM", "大理").isEmpty());
        assertTrue(service.pageByUser(-12L, 0, 1, false, "", "").isEmpty());
        assertFalse(service.setFavorite(-11L, trip.getId(), false));
        trips.flush();
        assertTrue(service.pageByUser(-11L, 0, 1, true, "", "").isEmpty());
    }

    @Test
    void dashboardWindows() {
        assertThrows(BusinessException.class, () -> admin.overview(0));
        assertEquals(7, admin.overview(7).getData().trend().size());
        assertEquals(30, admin.overview(30).getData().trend().size());
    }
}
