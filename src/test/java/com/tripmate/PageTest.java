package com.tripmate;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

// 화면(Thymeleaf)이 템플릿 오류 없이 그려지는지만 본다. 데이터는 화면의 jQuery 가 API 로 읽으니 API 테스트가 맡는다
@SpringBootTest
@AutoConfigureMockMvc
class PageTest {

    @Autowired
    MockMvc mvc;

    @Test
    void 로그인_전_화면은_오류_없이_열린다() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(view().name("index"))
                .andExpect(content().string(containsString("/img/share/home.jpg")))
                // 로그인 전이면 내 여행방을 부르지 않는다(home.js). 부르면 손님마다 401 이 쌓인다
                .andExpect(content().string(containsString("data-logged-in=\"false\"")));
        mvc.perform(get("/login")).andExpect(status().isOk()).andExpect(view().name("user/login"))
                // 왼쪽 장면은 보기용이라 화면 읽기와 탭 키가 건너뛰고, 멈추는 단추만 누를 수 있다
                .andExpect(content().string(containsString("class=\"stage-show\" aria-hidden=\"true\" inert")))
                .andExpect(content().string(containsString("aria-label=\"움직임 멈추기\"")));
        mvc.perform(get("/login").param("error", "")).andExpect(content().string(containsString("카카오 로그인에 실패")));
        mvc.perform(get("/login/done")).andExpect(status().isOk());
        mvc.perform(get("/trips/new")).andExpect(status().isOk()).andExpect(view().name("trip/new"));
        // 체험 방은 로그인 없이 열린다
        mvc.perform(get("/demo")).andExpect(status().isOk()).andExpect(view().name("trip/demo"))
                .andExpect(content().string(containsString("체험 방이에요")));
        mvc.perform(get("/join/abc123")).andExpect(content().string(containsString("data-invite-code=\"abc123\"")))
                .andExpect(content().string(containsString("data-invite-found=\"false\"")));
    }

    @Test
    void 방_화면은_탭과_방_번호가_들어간다() throws Exception {
        mvc.perform(get("/trips/1")).andExpect(view().name("trip/overview"))
                .andExpect(content().string(containsString("data-trip-id=\"1\"")))
                .andExpect(content().string(containsString("href=\"/trips/1/roles\"")));
        mvc.perform(get("/trips/1/survey")).andExpect(view().name("survey/survey"));
        mvc.perform(get("/trips/1/roles")).andExpect(view().name("role/roles"));
        mvc.perform(get("/trips/1/stays")).andExpect(view().name("stay/stays"));
        mvc.perform(get("/trips/1/receipt")).andExpect(view().name("trip/receipt"));
        mvc.perform(get("/trips/1/shopping")).andExpect(view().name("shopping/shopping"));
    }

    @Test
    void 정적_파일을_내려받을_수_있다() throws Exception {
        mvc.perform(get("/css/style.css")).andExpect(status().isOk());
        mvc.perform(get("/js/common.js")).andExpect(status().isOk());
        // 홈 화면에 추가(웹앱): 이름·아이콘·standalone
        mvc.perform(get("/manifest.json")).andExpect(status().isOk())
                .andExpect(content().string(containsString("\"standalone\"")));
        mvc.perform(get("/img/icon-512.png")).andExpect(status().isOk());
        // SVG 아이콘을 줘도 카톡 인앱 브라우저 등은 /favicon.ico 를 따로 찾는다
        mvc.perform(get("/favicon.ico")).andExpect(status().isOk());
    }

    @Test
    void 첫_화면_휴대폰에는_체험_방_화면이_그대로_들어_있다() throws Exception {
        var html = mvc.perform(get("/")).andReturn().getResponse().getContentAsString();
        for (var scene : new String[]{"shopping", "dues", "eve", "duty"}) {
            assertThat(html).contains("data-scene=\"" + scene + "\"");
        }
        // 이야기 장면이 누르는 단추(home.js SCENES)
        // "내가 할게" 단추는 demo-room.js 가 그려서 여기 없다
        for (var button : new String[]{"data-view=\"bring\"", "data-poke", "data-ride"}) {
            assertThat(html).contains(button);
        }
    }

    // 체험 방에서 눌러 본 단추가 실제 방에 다른 이름으로 있으면 다시 찾아야 한다. 한쪽만 고치면 여기서 걸린다
    @Test
    void 체험_방의_단추는_실제_방에도_같은_이름으로_있다() throws Exception {
        var demo = Files.readString(Path.of("src/main/resources/templates/trip/demo.html"));
        var room = demo.substring(0, demo.indexOf("class=\"demo-guide")); // 아래 안내 띠는 체험 방에만 있다
        var realRoom = readRealRoom();
        var names = Pattern.compile("<button[^>]*>([^<]*[가-힣][^<]*)</button>").matcher(room).results()
                .map(button -> button.group(1).trim().replace("&quot;", "\"")).collect(Collectors.toSet());
        assertThat(names).hasSizeGreaterThan(30).allSatisfy(name -> assertThat(realRoom).contains(name));

        // demo-room.js 가 그리는 단추
        var demoScript = Files.readString(Path.of("src/main/resources/static/js/demo-room.js"));
        for (var name : new String[]{"내가 챙길 것", "다시 추가", "내가 할게", "나와 역할 바꾸기",
                "내가 대신 할게", "내 역할 넘기기", "투표하기"}) {
            assertThat(demoScript + demo).contains(name);
            assertThat(realRoom).contains(name);
        }
    }

    // 같은 일을 하는 단추가 화면마다 다른 이름이면 헷갈린다. 추가·수정·삭제·저장·취소만 쓴다
    @Test
    void 단추에_같은_뜻의_다른_이름을_쓰지_않는다() throws Exception {
        var oldNames = Pattern.compile("(?:>|')[^<'\\n]{0,20}(더하기|고치기|지우기|내려놓기|다 했어요)(?:<|')");
        assertThat(oldNames.matcher(readRealRoom()).results().map(MatchResult::group)).isEmpty();
    }

    // 체험 방과 소개 페이지를 뺀 화면과 스크립트 글 전부
    private String readRealRoom() throws IOException {
        var text = new StringBuilder();
        try (var files = Files.walk(Path.of("src/main/resources"))) {
            for (var file : files.filter(Files::isRegularFile).toList()) {
                var name = file.getFileName().toString();
                if (!name.endsWith(".html") && !name.endsWith(".js")) continue;
                if (name.startsWith("demo") || name.startsWith("home") || name.startsWith("index")) continue;
                text.append(Files.readString(file));
            }
        }
        return text.toString();
    }

    // 이름이 같으면 뒤의 함수가 앞의 것을 조용히 덮는다. 그래서 다녀온 뒤 영수증에 내 몫이 안 나온 적이 있다
    @Test
    void 스크립트_한_파일에_이름이_같은_함수가_없다() throws Exception {
        var functionStart = Pattern.compile("(?m)^function \\w+\\(");
        var names = new ArrayList<String>();
        try (var files = Files.list(Path.of("src/main/resources/static/js"))) {
            for (var file : files.toList()) {
                functionStart.matcher(Files.readString(file)).results()
                        .forEach(found -> names.add(file.getFileName() + " " + found.group()));
            }
        }
        assertThat(names).isNotEmpty().doesNotHaveDuplicates();
    }

    @Test
    void 첫_화면_위쪽에_다시_온_사람이_들어올_로그인_길이_있다() throws Exception {
        var html = mvc.perform(get("/")).andReturn().getResponse().getContentAsString();
        assertThat(html).contains("id=\"header-login\"").contains("href=\"/login\"")
                .doesNotContain("id=\"header-trips\"");
    }

    @Test
    void 로그인했으면_새로고침해도_로그인_글씨가_비치지_않는다() throws Exception {
        var session = TestLogin.as(mvc, "재현");
        var home = mvc.perform(get("/").session(session)).andReturn().getResponse().getContentAsString();
        assertThat(home).contains("id=\"header-trips\"").doesNotContain("id=\"header-login\"");

        var newTrip = mvc.perform(get("/trips/new").session(session)).andReturn().getResponse().getContentAsString();
        assertThat(newTrip).doesNotContain("방장만 카카오로 한 번 로그인해요");

        var privacy = mvc.perform(get("/privacy").session(session)).andReturn().getResponse().getContentAsString();
        assertThat(privacy).contains("id=\"btn-withdraw\"");
    }
}
