package com.tripmate.service;

import com.tripmate.entity.VisitCount;
import com.tripmate.repository.VisitCountRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.Map;

// 소개 페이지를 본 사람이 방까지 만드는지 보려고 자리마다 숫자만 센다(누구인지는 받지 않는다)
@Service
public class VisitService {

    // 서버가 외국 시각으로 돌아도 하루는 한국 날짜로 끊는다
    public static final ZoneId KOREA = ZoneId.of("Asia/Seoul");

    private final VisitCountRepository visitCountRepository;

    public VisitService(VisitCountRepository visitCountRepository) {
        this.visitCountRepository = visitCountRepository;
    }

    public void add(VisitCount.Place place, LocalDate day) {
        if (visitCountRepository.addOne(day, place) > 0) return;
        try {
            visitCountRepository.save(new VisitCount(day, place));
        } catch (DataIntegrityViolationException e) {
            visitCountRepository.addOne(day, place); // 그날 첫 사람이 둘이라 다른 쪽이 먼저 줄을 만들었다
        }
    }

    // 한 번도 안 열린 자리는 0
    public Map<VisitCount.Place, Long> sum(LocalDate from, LocalDate to) {
        var totals = new EnumMap<VisitCount.Place, Long>(VisitCount.Place.class);
        for (var place : VisitCount.Place.values()) totals.put(place, 0L);
        visitCountRepository.sumByPlace(from, to).forEach(row -> totals.put(row.getPlace(), row.getTotal()));
        return totals;
    }
}
