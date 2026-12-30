package com.tripmate.component;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.ServerSocket;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class LinkPreviewTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "http://127.0.0.1/", "http://localhost:8080/api", "http://10.1.2.3/", "http://192.168.0.1/",
            "http://169.254.169.254/latest/meta-data", "http://[::1]/", "http://0.0.0.0/", "file:///etc/passwd",
            "http://100.100.100.200/latest/meta-data", "http://8.8.8.8:6379/", "http://[64:ff9b::a00:1]/",
            "http://192.0.0.192/latest/meta-data", "http://0.0.0.1/", "http://240.0.0.1/", "http://[fd12::10]/",
            "http://[::127.0.0.1]/", "http://[2002:7f00:1::]/", "http://[2001:0:7f00:1::]/",
            "http://198.18.0.1/", "http://198.19.255.254/",
    })
    void 내부_주소와_http_아닌_주소는_막는다(String url) {
        assertThatThrownBy(() -> LinkPreview.requirePublic(URI.create(url)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://1.1.1.1/", "https://100.128.0.1/", "https://192.0.1.1/", "https://198.20.0.1/",
            "https://[2606:4700:4700::1111]/", "https://[2001:4860:4860::8888]/"})
    void 공인_주소는_지나간다(String url) throws IOException {
        assertThat(LinkPreview.requirePublic(URI.create(url))).isNotNull();
    }

    @Test
    void 느린_링크_스무_개를_읽는_동안_더_온_것은_기다리지_않고_비운다() {
        var finish = new CountDownLatch(1);
        var started = new CountDownLatch(LinkPreview.MAX_READING);
        var found = new LinkPreview.Result("숲속 독채", null, null, null);
        var slow = new LinkPreview() {
            @Override
            Result read(URI uri) {
                started.countDown();
                awaitQuietly(finish);
                return found;
            }
        };
        var pool = Executors.newFixedThreadPool(LinkPreview.MAX_READING);
        var waiting = IntStream.range(0, LinkPreview.MAX_READING)
                .mapToObj(i -> "https://slow.example/" + i)
                .map(url -> CompletableFuture.supplyAsync(() -> slow.fetch(url), pool))
                .toList();
        awaitQuietly(started);
        assertThat(slow.fetch("https://slow.example/21")).isEqualTo(LinkPreview.Result.EMPTY);

        finish.countDown();
        assertThat(waiting).allSatisfy(each -> assertThat(each.join()).isEqualTo(found));
        pool.shutdown();
        // 자리가 나면 다시 읽는다
        assertThat(slow.fetch("https://slow.example/22")).isEqualTo(found);
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void 이상한_페이지가_낸_어떤_오류도_빈_미리보기로_끝난다() {
        var broken = new LinkPreview() {
            @Override
            Result read(URI uri) {
                return parse("<script type=\"application/ld+json\">{ \"@type\": \"Hotel\", \"name\": \"숲속\", "
                        + "\"numberOfBedrooms\": 3000000000 }</script>", uri);
            }
        };
        assertThat(broken.fetch("https://stay.example.com/")).isEqualTo(LinkPreview.Result.EMPTY);
    }

    @Test
    void 막힌_주소면_빈_미리보기를_준다() {
        assertThat(new LinkPreview().fetch("http://127.0.0.1:8080/api/trips/1")).isEqualTo(LinkPreview.Result.EMPTY);
    }

    @Test
    void og_태그를_읽고_상대_이미지_주소를_절대로_바꾼다() {
        var html = """
                <html><head>
                <meta property="og:title" content="숲속 독채 &amp; 바베큐">
                <meta content='/img/a.jpg' property='og:image'>
                <title>다른 제목</title>
                </head></html>
                """;
        var result = LinkPreview.parse(html, URI.create("https://stay.example.com/rooms/1"));
        assertThat(result.title()).isEqualTo("숲속 독채 & 바베큐");
        assertThat(result.imageUrl()).isEqualTo("https://stay.example.com/img/a.jpg");
    }

    @Test
    void 구조화_데이터에서_가장_낮은_원화_가격을_읽는다() {
        var html = """
                <script type="application/ld+json">{"@type":"Hotel","makesOffer":[{"priceSpecification":{"price":238640,"priceCurrency":"KRW",
                "priceComponent":[{"price":320000,"priceCurrency":"KRW"},{"price":-81360,"priceCurrency":"KRW"}]}}]}</script>
                <script type="application/ld+json">{"@type":"Hotel","offers":{"price":"99","priceCurrency":"USD"}}</script>
                """;
        assertThat(LinkPreview.lowestPrice(html)).isEqualTo(238640);
        assertThat(LinkPreview.lowestPrice("<html></html>")).isNull();
    }

    @Test
    void 예약_사이트_제목에서_숙소_이름만_남긴다() {
        assertThat(LinkPreview.shortTitle("가평 BROOK5(브룩5), 남이섬·가평읍, 가평 - 여기어때 특가")).isEqualTo("가평 BROOK5(브룩5)");
        assertThat(LinkPreview.shortTitle("숲속 독채 | 에어비앤비")).isEqualTo("숲속 독채");
        assertThat(LinkPreview.shortTitle("강변 펜션")).isEqualTo("강변 펜션");
    }

    @Test
    void og_제목이_없으면_title_태그를_쓰고_이상한_이미지_주소는_버린다() {
        var html = "<title> 강변 펜션 </title><meta property=\"og:image\" content=\"javascript:alert(1)\">";
        var result = LinkPreview.parse(html, URI.create("https://stay.example.com/"));
        assertThat(result.title()).isEqualTo("강변 펜션");
        assertThat(result.imageUrl()).isNull();
    }

    @Test
    void 구조화_데이터의_숙소_이름을_먼저_쓰고_괄호_안_쉼표에서_자르지_않는다() {
        // 에어비앤비 꼴: og:title 은 "펜션 · 가평군 · ★4.91 · ..." 이고 숙소 이름은 구조화 데이터에만 있다
        var html = """
                <meta property="og:title" content="펜션 · 가평군 · ★4.91 · 침실 1개 · 욕실 1개">
                <meta property="og:image" content="https://img.example.com/room.jpg">
                <script type="application/ld+json">{"@type":"Product","name":"상품 이름"}</script>
                <script type="application/ld+json">{"@type":"VacationRental","name":"Y1호 다락방(포차바베큐, 불멍)",
                "description":"[예약 전 확인] 개별 바베큐는 실내형입니다"}</script>
                <script type="application/ld+json">{"@type":"Accommodation","numberOfBedrooms":3}</script>
                """;
        var result = LinkPreview.parse(html, URI.create("https://www.airbnb.co.kr/rooms/1"));
        assertThat(result.title()).isEqualTo("Y1호 다락방(포차바베큐, 불멍)");
        assertThat(result.imageUrl()).isEqualTo("https://img.example.com/room.jpg");
        assertThat(result.hints()).contains("개별 바베큐", "침실 3개");
    }

    @Test
    void graph_안의_숙소와_시설_목록을_읽고_없는_시설은_뺀다() {
        // og 태그가 하나도 없는 펜션 홈페이지 꼴. 사진도 구조화 데이터에서
        var html = """
                <script type="application/ld+json">{"@context":"https://schema.org","@graph":[
                  {"@type":"WebSite","name":"사이트 이름"},
                  {"@type":["LodgingBusiness","LocalBusiness"],"name":"강변 펜션","image":{"url":"/img/main.jpg"},
                   "amenityFeature":[{"name":"바베큐","value":true},{"name":"노래방","value":false},{"name":"엘리베이터"}]}
                ]}</script>
                <script type="application/ld+json">{ 깨진 블록</script>
                """;
        var result = LinkPreview.parse(html, URI.create("https://riverside.example.com/"));
        assertThat(result.title()).isEqualTo("강변 펜션");
        assertThat(result.imageUrl()).isEqualTo("https://riverside.example.com/img/main.jpg");
        assertThat(result.hints()).contains("바베큐", "엘리베이터").doesNotContain("노래방");
    }

    @Test
    void 지도_앱_껍데기는_빈_미리보기를_준다() {
        var html = """
                <meta property="og:title" content="네이버 지도">
                <meta property="og:image" content="https://ssl.pstatic.net/static/maps/assets/images/og-map-400x200.png">
                """;
        assertThat(LinkPreview.parse(html, URI.create("https://map.naver.com/p/entry/place/1")))
                .isEqualTo(LinkPreview.Result.EMPTY);
    }

    @Test
    void 쪼개_보낸_EUC_KR_페이지도_한글이_깨지지_않는다() throws Exception {
        var euckr = Charset.forName("MS949");
        var body = "<meta charset=\"euc-kr\"><title>가평 똠방각하 펜션</title>".getBytes(euckr);
        var half = body.length / 2; // 한글 한 글자가 두 조각에 걸치게 자른다
        var raw = new ByteArrayOutputStream();
        raw.write("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nTransfer-Encoding: chunked\r\n\r\n"
                .getBytes(StandardCharsets.ISO_8859_1));
        raw.write((Integer.toHexString(half) + "\r\n").getBytes(StandardCharsets.ISO_8859_1));
        raw.write(body, 0, half);
        raw.write(("\r\n" + Integer.toHexString(body.length - half) + "\r\n").getBytes(StandardCharsets.ISO_8859_1));
        raw.write(body, half, body.length - half);
        raw.write("\r\n0\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));

        var reply = LinkPreview.parseReply(raw.toByteArray());
        assertThat(reply.status()).isEqualTo(200);
        assertThat(LinkPreview.parse(reply.body(), URI.create("https://pension.example.com/")).title())
                .isEqualTo("가평 똠방각하 펜션");
    }

    @Test
    void 조각_크기를_터무니없이_크게_적어도_있는_만큼만_읽는다() {
        var body = "7fffffff\r\n가평".getBytes(StandardCharsets.UTF_8);
        assertThat(LinkPreview.unchunk(body)).asString(StandardCharsets.UTF_8).isEqualTo("가평");
    }

    @Test
    void 번호_꼴_글자와_이름_꼴_글자를_푼다() {
        assertThat(LinkPreview.decode("&#44032;&#xD3C9; &amp; &quot;숲&quot;")).isEqualTo("가평 & \"숲\"");
        assertThat(LinkPreview.decode("&amp;#44032;")).isEqualTo("&#44032;");
    }

    @Test
    void DNS를_다시_찾지_않고_검사한_IP로_직접_연결한다() throws Exception {
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/stay", exchange -> {
            var bytes = "<title>직접 연결한 숙소</title>".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            var port = server.getAddress().getPort();
            var uri = URI.create("http://unresolvable.invalid:" + port + "/stay");
            var reply = LinkPreview.sendGet(uri, InetAddress.getLoopbackAddress());
            assertThat(reply.status()).isEqualTo(200);
            assertThat(LinkPreview.parse(reply.body(), uri).title()).isEqualTo("직접 연결한 숙소");
        } finally {
            server.stop(0);
        }
    }

    // 암호를 맞추는 첫머리만 보내고 1초에 한 바이트씩 끄는 서버. 바이트가 올 때마다 5초를 새로 세면 끝나지 않는다
    @Test
    void 한_바이트씩_끄는_서버는_전체_시간으로_끊는다() throws Exception {
        try (var server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            CompletableFuture.runAsync(() -> dripHandshake(server));
            var uri = URI.create("https://localhost:" + server.getLocalPort() + "/");

            assertTimeoutPreemptively(Duration.ofSeconds(12), () ->
                    assertThatThrownBy(() -> LinkPreview.sendGet(uri, InetAddress.getLoopbackAddress()))
                            .isInstanceOf(IOException.class));
        }
    }

    private static void dripHandshake(ServerSocket server) {
        try (var client = server.accept()) {
            var out = client.getOutputStream();
            out.write(new byte[]{0x16, 0x03, 0x03, 0x40, 0x00});   // 암호 맞추기 조각이고 16384바이트가 온다는 머리
            for (var i = 0; i < 20; i++) {
                out.write(0);
                out.flush();
                Thread.sleep(1000);
            }
        } catch (IOException | InterruptedException e) {
            // 우리 쪽이 끊으면 여기로 온다. 시험이 바라는 일이다
        }
    }

    @Test
    void 태그만_가득한_이상한_페이지도_금방_읽는다() {
        // 정규식 길이를 묶지 않으면 길이의 제곱만큼 걸려 이만한 글이면 몇 분씩 멈춘다
        var size = 400_000;
        for (var piece : List.of("<meta ", "<title", "<script application/ld+json", "<script application/ld+json>")) {
            var html = piece.repeat(size / piece.length());
            assertTimeoutPreemptively(Duration.ofSeconds(10),
                    () -> LinkPreview.parse(html, URI.create("https://stay.example.com/")));
        }
    }
}
