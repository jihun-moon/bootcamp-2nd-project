package com.tripmate.component;

import com.tripmate.repository.MemberRepository;
import com.tripmate.service.ReminderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.function.BiConsumer;

// 때맞춰 카톡 보내기의 시계. 방장이 켠 방에만 하루 세 번 살핀다. 무엇을 누구에게 보낼지는 ReminderService 가 정한다
@Component
public class TripReminder {

    private static final Logger log = LoggerFactory.getLogger(TripReminder.class);
    private static final String KOREA = "Asia/Seoul";

    private final MemberRepository memberRepository;
    private final ReminderService reminderService;

    public TripReminder(MemberRepository memberRepository, ReminderService reminderService) {
        this.memberRepository = memberRepository;
        this.reminderService = reminderService;
    }

    @Scheduled(cron = "0 0 8 * * *", zone = KOREA)
    public void morning() {
        forEachTrip(reminderService::sendDepartureDay);
    }

    @Scheduled(cron = "0 0 11 * * *", zone = KOREA)
    public void afterTrip() {
        forEachTrip(reminderService::sendMoneyLeft);
    }

    // 저녁 7시. 퇴근하고 짐을 싸거나 장을 볼 시간이 남아 있다
    @Scheduled(cron = "0 0 19 * * *", zone = KOREA)
    public void evening() {
        forEachTrip(reminderService::sendBeforeDeparture);
    }

    // 한 방이 실패해도 나머지 방은 보낸다
    private void forEachTrip(BiConsumer<Long, LocalDate> send) {
        var today = LocalDate.now();
        var lastStart = today.plusDays(ReminderService.TODO_DAYS_BEFORE);
        for (var tripId : memberRepository.findAutoTalkTripIds(lastStart, today.minusDays(1))) {
            try {
                send.accept(tripId, today);
            } catch (RuntimeException e) {
                log.warn("방 {} 의 때맞춰 카톡을 못 보냈다: {}", tripId, e.getMessage());
            }
        }
    }
}
