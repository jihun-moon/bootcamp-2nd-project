package com.tripmate;

import com.tripmate.entity.AppUser;
import com.tripmate.entity.Role;
import com.tripmate.entity.RoleKind;
import com.tripmate.entity.Trip;
import com.tripmate.repository.AppUserRepository;
import com.tripmate.repository.RoleRepository;
import com.tripmate.repository.TripRepository;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

// 시험에서만 쓰는 예시 방(id 1). 참여자마다 계정("test:이름")을 붙여 두고, TestLogin 이 그 계정으로 세션을 만든다.
// 서비스(src/main)에는 예시 방도 개발용 로그인도 없다
@Configuration
public class TestTripData {

    @Bean
    ApplicationRunner loadTestTrip(TripRepository tripRepository, RoleRepository roleRepository,
            AppUserRepository appUserRepository) {
        return args -> {
            if (tripRepository.count() > 0) return;

            // 날짜를 박아 두면 그날이 지난 뒤 "떠나기 전" 시험들이 깨진다
            var start = LocalDate.now().plusDays(20);
            var trip = new Trip("겨울 펜션 2박 3일", "가평", start, start.plusDays(2));
            var names = List.of("재현", "민지", "도윤", "서연", "하준", "지우", "예린", "시우");
            for (var name : names) {
                var user = appUserRepository.save(new AppUser("test:" + name, name, null));
                trip.addMember(user, name, name.equals("재현"));
            }
            tripRepository.save(trip);
            roleRepository.saveAll(Arrays.stream(RoleKind.values()).map(kind -> new Role(trip, kind)).toList());
        };
    }
}
