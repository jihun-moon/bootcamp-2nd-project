package com.tripmate.repository;

import com.tripmate.entity.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AppUserRepository extends JpaRepository<AppUser, Long> {

    // select ... from app_user where login_id = ?
    Optional<AppUser> findByLoginId(String loginId);
}
