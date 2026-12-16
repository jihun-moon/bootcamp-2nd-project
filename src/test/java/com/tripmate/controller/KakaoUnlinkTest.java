package com.tripmate.controller;

import com.tripmate.entity.AppUser;
import com.tripmate.repository.AppUserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 카카오 연결 해제 웹훅. 시험에서는 어드민 키를 "test-admin-key" 로 둔다
@SpringBootTest(properties = "tripmate.kakao.admin-key=test-admin-key")
@AutoConfigureMockMvc
@Transactional
class KakaoUnlinkTest {

    private static final String KAKAO_AUTH = "KakaoAK test-admin-key";

    @Autowired
    MockMvc mvc;
    @Autowired
    AppUserRepository appUserRepository;

    @Test
    void 카카오에서_연결을_끊으면_계정이_지워진다() throws Exception {
        appUserRepository.save(new AppUser("kakao:4000000001", "하늘", null));

        mvc.perform(post("/kakao/unlink").header("Authorization", KAKAO_AUTH)
                        .param("app_id", "1659459").param("user_id", "4000000001")
                        .param("referrer_type", "UNLINK_FROM_APPS"))
                .andExpect(status().isOk());

        assertThat(appUserRepository.findByLoginId("kakao:4000000001")).isEmpty();
    }

    @Test
    void GET_으로_와도_지우고_없는_사람이어도_200() throws Exception {
        appUserRepository.save(new AppUser("kakao:4000000002", "바다", null));

        mvc.perform(get("/kakao/unlink").header("Authorization", KAKAO_AUTH).param("user_id", "4000000002"))
                .andExpect(status().isOk());
        mvc.perform(get("/kakao/unlink").header("Authorization", KAKAO_AUTH).param("user_id", "4000000002"))
                .andExpect(status().isOk());

        assertThat(appUserRepository.findByLoginId("kakao:4000000002")).isEmpty();
    }

    @Test
    void 어드민_키가_틀리면_지우지_않는다() throws Exception {
        appUserRepository.save(new AppUser("kakao:4000000003", "구름", null));

        mvc.perform(post("/kakao/unlink").header("Authorization", "KakaoAK wrong").param("user_id", "4000000003"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/kakao/unlink").param("user_id", "4000000003"))
                .andExpect(status().isUnauthorized());

        assertThat(appUserRepository.findByLoginId("kakao:4000000003")).isPresent();
    }
}
