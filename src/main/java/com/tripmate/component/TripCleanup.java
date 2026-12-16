package com.tripmate.component;

import com.tripmate.repository.TripRepository;
import com.tripmate.service.TripService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

// 끝난 지 1년 지난 방을 지운다(개인정보처리방침의 보관 기간). 2탄 방을 열 만한 기간은 넉넉히 둔다
@Component
public class TripCleanup {

    private static final Logger log = LoggerFactory.getLogger(TripCleanup.class);
    private static final int KEEP_YEARS = 1;

    private final TripRepository tripRepository;
    private final TripService tripService;

    public TripCleanup(TripRepository tripRepository, TripService tripService) {
        this.tripRepository = tripRepository;
        this.tripService = tripService;
    }

    // 매일 새벽 4시. 방마다 따로 지워서(TripService.delete 가 한 방씩 트랜잭션) 한 방이 실패해도 나머지는 지운다
    @Scheduled(cron = "0 0 4 * * *", zone = "Asia/Seoul")
    public void deleteOldTrips() {
        var before = LocalDate.now().minusYears(KEEP_YEARS);
        for (var trip : tripRepository.findByEndDateBefore(before)) {
            try {
                tripService.delete(trip.getId());
            } catch (RuntimeException e) {
                log.warn("오래된 방 {} 을 못 지웠다: {}", trip.getId(), e.getMessage());
            }
        }
    }
}
