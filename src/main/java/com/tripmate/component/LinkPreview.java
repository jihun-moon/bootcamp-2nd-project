package com.tripmate.component;

import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// 숙소 링크의 이름·사진·소개 글을 읽는다. 크롤링은 하지 않고 검색엔진·메신저에 보이라고 둔 공개 정보만 본다.
// 사이트마다 따로 맞추지 않고 어느 페이지든 같은 차례로 읽는다:
//   이름  schema.org 숙소 구조화 데이터의 name → og:title → twitter:title → <title>
//   사진  og:image → twitter:image → 구조화 데이터의 image
//   조건  제목·소개 글·구조화 데이터의 시설 목록(amenityFeature)·침실 수를 모아 Amenity.guess 에 넘긴다
// 사용자가 준 주소로 서버가 직접 요청하므로 내부망(localhost, 10.x, 클라우드 메타데이터 169.254...)으로 못 가게 막는다
@Component
public class LinkPreview {

    // hints 는 저장하지 않고 조건 낱말 찾기(Amenity.guess)에만 쓴다
    public record Result(String title, String imageUrl, String hints, Integer price) {
        public static final Result EMPTY = new Result(null, null, null, null);
    }

    record HttpReply(int status, String location, String body) {
    }

    // 구조화 데이터에서 찾은 숙소 하나
    record Lodging(String name, String image, String hints) {
        static final Lodging EMPTY = new Lodging(null, null, "");
    }

    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    private static final Duration LIMIT = Duration.ofSeconds(8);
    private static final int MAX_BYTES = 768 * 1024;
    private static final int MAX_REDIRECTS = 3;
    // 읽는 동안 서버의 일꾼(스레드)을 하나씩 붙잡는다. 느린 사이트 링크가 몰려도 다른 화면은 돌게 한꺼번에 이만큼만 읽는다
    static final int MAX_READING = 20;
    // 제목은 카드에 쓰기 넉넉한 만큼만 남긴다
    private static final int MAX_TEXT = 200;
    // 조건 찾기 글. 소개 글 앞쪽과 시설 목록이면 충분하다. 길수록 엉뚱한 낱말에 걸린다
    private static final int MAX_HINTS = 2000;
    // 천 원 아래는 1박 값으로 보지 않는다
    private static final int MIN_PRICE = 1000;
    private static final byte[] HEADER_END = "\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    // 태그 길이를 묶어 둔다. "<meta<meta<meta..." 만 가득한 페이지면 [^>]* 는 길이의 제곱만큼 걸려 서버가 몇 분씩 멈춘다
    private static final Pattern META = Pattern.compile("<meta\\b[^>]{0,2000}>", Pattern.CASE_INSENSITIVE);
    private static final Pattern LD_JSON_START = Pattern.compile(
            "<script[^<>]{0,300}application/ld\\+json[^<>]{0,300}>", Pattern.CASE_INSENSITIVE);
    private static final Pattern SCRIPT_END = Pattern.compile("</script>", Pattern.CASE_INSENSITIVE);
    private static final Pattern PRICE = Pattern.compile("\"(?:price|lowPrice)\"\\s*:\\s*\"?(\\d{4,9})(?:\\.\\d+)?\"?");
    private static final Pattern TITLE = Pattern.compile("<title[^<>]{0,300}>([^<]{1,300})</title>", Pattern.CASE_INSENSITIVE);
    // <meta charset="euc-kr"> 나 <meta http-equiv="Content-Type" content="text/html; charset=euc-kr">
    private static final Pattern CHARSET = Pattern.compile("charset\\s*=\\s*[\"']?([\\w-]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern NUMERIC_ENTITY = Pattern.compile("&#(x?)([0-9a-fA-F]{1,6});");
    // 지도 앱 첫 화면 제목. 장소 페이지가 아니라 앱 껍데기를 읽은 것이라 이름으로 쓰지 않는다(공유 글의 이름이 대신 들어간다)
    private static final Set<String> APP_TITLES =
            Set.of("네이버 지도", "NAVER Map", "네이버 플레이스", "카카오맵", "Kakao Map", "다음지도");
    // schema.org 에서 숙소를 뜻하는 타입. Product·Organization 처럼 숙소가 아닌 것은 이름으로 쓰지 않는다
    private static final Set<String> LODGING_TYPES = Set.of("Hotel", "Motel", "Hostel", "Resort", "LodgingBusiness",
            "BedAndBreakfast", "Campground", "VacationRental", "Accommodation", "House", "Apartment", "Suite",
            "HotelRoom", "Room");
    private static final Pattern KAKAO_ITEM = Pattern.compile("(?:^|&)itemId=(\\d{1,15})");
    // 메타 태그마다 정규식을 새로 만들면 숙소 하나에 수백 개가 생긴다. 쓰는 속성 셋만 미리 만들어 둔다
    private static final Map<String, Pattern> ATTRS = Map.of(
            "property", attrPattern("property"), "name", attrPattern("name"), "content", attrPattern("content"));

    private final Semaphore reading = new Semaphore(MAX_READING);

    // 미리보기는 있으면 좋은 것이다. 못 가져오면 빈 값을 주고 숙소는 그대로 저장한다.
    // 남의 페이지라 무엇이 올지 모른다(침실 수 30억, 깨진 chunked). 어떤 오류가 나도 미리보기만 비운다
    public Result fetch(String url) {
        if (!reading.tryAcquire()) return Result.EMPTY;
        try {
            return read(URI.create(url));
        } catch (IOException | RuntimeException e) {
            return Result.EMPTY;
        } finally {
            reading.release();
        }
    }

    // LIMIT 은 요청 하나의 한도라 다른 주소로 넘어갈 때마다 새로 센다. 그래서 넘어가기 전에도 LIMIT 이 지났는지 본다
    Result read(URI uri) throws IOException {
        var deadline = Instant.now().plus(LIMIT);
        for (var hop = 0; hop <= MAX_REDIRECTS && Instant.now().isBefore(deadline); hop++) {
            uri = placePage(uri);
            var address = requirePublic(uri);
            var reply = sendGet(uri, address);
            var redirected = reply.status() >= 300 && reply.status() < 400;
            if (redirected && reply.location() != null) {
                uri = uri.resolve(reply.location());
                continue;
            }
            if (reply.status() != 200) return Result.EMPTY;
            return parse(reply.body(), uri);
        }
        return Result.EMPTY;
    }

    // 카카오맵 공유 링크(kko.to)는 map.kakao.com/?itemId=123 으로 넘어간다. 그 주소는 미리보기 태그가 없는 지도 화면이라
    // 같은 장소의 소개 페이지(place.map.kakao.com/123, og:title·사진 있음)로 바꿔 읽는다
    static URI placePage(URI uri) {
        if (!"map.kakao.com".equals(uri.getHost()) || uri.getRawQuery() == null) return uri;
        var item = KAKAO_ITEM.matcher(uri.getRawQuery());
        return item.find() ? URI.create("https://place.map.kakao.com/" + item.group(1)) : uri;
    }

    // DNS 리바인딩을 막으려 검사에 통과한 공인 IP 를 돌려주고, 연결할 때 DNS 를 다시 찾지 않고 이 IP 로 직접 붙는다
    static InetAddress requirePublic(URI uri) throws IOException {
        var scheme = uri.getScheme();
        if (!"http".equals(scheme) && !"https".equals(scheme)) throw new IllegalArgumentException("http(s) 만");
        if (uri.getHost() == null) throw new IllegalArgumentException("호스트 없음");
        // 내부 관리 포트(8080, 6379 등)를 두드리는 데 쓰이지 않게 웹 기본 포트만
        var port = uri.getPort();
        if (port != -1 && port != 80 && port != 443) throw new IllegalArgumentException("포트");
        var addresses = InetAddress.getAllByName(uri.getHost());
        for (var address : addresses) {
            if (!isPublic(address)) throw new IllegalArgumentException("내부 주소");
        }
        return addresses[0];
    }

    private static boolean isPublic(InetAddress address) {
        var local = address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress()
                || address.isAnyLocalAddress() || address.isMulticastAddress();
        if (local) return false;
        var bytes = address.getAddress();
        var first = bytes[0] & 0xFF;
        var second = bytes[1] & 0xFF;
        if (bytes.length == 4) {
            // 100.64.0.0/10 과 192.0.0.0/24 에는 메타데이터 서버를 두는 클라우드가 있다(100.100.100.200).
            // 198.18.0.0/15 는 장비 시험용 안쪽 주소, 0.x 와 240.x 부터는 예약된 주소다
            var metadata = (first == 100 && (second & 0xC0) == 64) || (first == 192 && second == 0 && bytes[2] == 0);
            var testNetwork = first == 198 && (second & 0xFE) == 18;
            return first != 0 && first < 240 && !metadata && !testNetwork;
        }
        // IPv6 의 공인 주소는 2000::/3 뿐이다. 그 밖은 내부망(fc00::/7)이거나 IPv4 를 감싼 주소(::127.0.0.1, 64:ff9b::)다.
        // 그 안의 2002::/16 과 2001:0::/32 도 안쪽에 IPv4 가 들어 있어 뺀다
        var wrapsIpv4 = first == 0x20 && (second == 0x02 || (second == 0x01 && bytes[2] == 0 && bytes[3] == 0));
        return (first & 0xE0) == 0x20 && !wrapsIpv4;
    }

    // 리다이렉트도 직접 따라가고, 호스트 이름 대신 이미 검사한 IP(address)로 소켓을 바로 연다
    static HttpReply sendGet(URI uri, InetAddress address) throws IOException {
        try (var socket = openSocket(uri, address)) {
            var path = (uri.getRawPath() == null || uri.getRawPath().isEmpty()) ? "/" : uri.getRawPath();
            if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();
            var hostHeader = (uri.getPort() == -1) ? uri.getHost() : uri.getHost() + ":" + uri.getPort();
            // 카톡·슬랙 미리보기처럼 "compatible; 이름" 꼴로 우리라고 밝힌다. 브라우저인 척하지 않는다
            var request = "GET " + path + " HTTP/1.1\r\n"
                    + "Host: " + hostHeader + "\r\n"
                    + "User-Agent: Mozilla/5.0 (compatible; TripMate-LinkPreview/1.0)\r\n"
                    + "Accept: text/html\r\n"
                    + "Accept-Language: ko-KR,ko;q=0.9\r\n"
                    + "Connection: close\r\n\r\n";

            var out = socket.getOutputStream();
            out.write(request.getBytes(StandardCharsets.UTF_8));
            out.flush();

            return parseReply(socket.getInputStream().readNBytes(MAX_BYTES));
        }
    }

    static Result parse(String html, URI base) {
        var meta = readMeta(html);
        var lodging = readLodging(html);
        var pageTitle = clean(firstNonNull(meta.get("og:title"), meta.get("twitter:title"), titleTag(html)));
        var shortName = shortTitle(pageTitle);
        // 구조화 데이터의 이름은 이미 숙소 이름만이라 자르지 않는다. "다락방(바베큐, 불멍)" 의 괄호가 쉼표에서 잘린다
        var name = (lodging.name() != null) ? lodging.name() : shortName;
        // 제목이 없거나 앱 이름뿐이면 사진도 앱 기본 그림(네이버 지도 og-map)이라 같이 버린다
        if (name == null || (lodging.name() == null && APP_TITLES.contains(shortName))) return Result.EMPTY;

        var image = firstNonNull(meta.get("og:image"), meta.get("twitter:image"), lodging.image());
        var hints = joinHints(pageTitle, meta.get("og:description"), meta.get("description"), lodging.hints());
        return new Result(name, absoluteHttp(image, base), hints, lowestPrice(html));
    }

    // 회원가·정가처럼 값이 여럿이면 가장 낮은 값. 할인 금액(-81360)처럼 음수나 천 원 아래 값은 버린다
    static Integer lowestPrice(String html) {
        Integer lowest = null;
        for (var json : jsonBlocks(html)) {
            if (!json.contains("KRW")) continue;
            var prices = PRICE.matcher(json);
            while (prices.find()) {
                var value = Integer.parseInt(prices.group(1));
                if (value >= MIN_PRICE && (lowest == null || value < lowest)) lowest = value;
            }
        }
        return lowest;
    }

    // 예약 사이트 제목은 "가평 BROOK5(브룩5), 남이섬·가평읍, 가평 - 여기어때 특가" 꼴이다. 카드에는 숙소 이름만 있으면 된다.
    // 끝의 " - 사이트 이름"·" | 사이트 이름"을 떼고, 쉼표 뒤 지역 설명도 뗀다. 다 떼어 비면 원래 제목을 쓴다
    static String shortTitle(String title) {
        if (title == null) return null;
        var name = title;
        for (var sep : new String[]{" - ", " | ", " : "}) {
            var at = name.lastIndexOf(sep);
            if (at > 0) name = name.substring(0, at);
        }
        var comma = name.indexOf(", ");
        if (comma > 0) name = name.substring(0, comma);
        return name.isBlank() ? title : name.strip();
    }

    // { "@type": "Hotel", "name": "가평 용추스케치", "image": ["https://..."], "description": "...",
    //   "amenityFeature": [ { "@type": "LocationFeatureSpecification", "name": "바베큐" } ] }
    // 페이지에 블록이 여럿이고 @graph 나 배열 안에 숨어 있기도 해서 다 뒤져 숙소 타입을 처음 찾은 것을 쓴다
    static Lodging readLodging(String html) {
        var roots = readJsonBlocks(html);
        for (var root : roots) {
            var lodging = findLodging(root);
            if (lodging == null) continue;
            var name = clean(text(lodging, "name"));
            return new Lodging(name, firstImage(lodging.path("image")), lodgingHints(roots, lodging));
        }
        return Lodging.EMPTY;
    }

    // <script type="application/ld+json"> 안의 글들
    private static List<String> jsonBlocks(String html) {
        var blocks = new ArrayList<String>();
        var start = LD_JSON_START.matcher(html);
        var end = SCRIPT_END.matcher(html);
        var from = 0;
        while (start.find(from) && end.find(start.end())) {
            blocks.add(html.substring(start.end(), end.start()));
            from = end.end();
        }
        return blocks;
    }

    // 깨진 블록 하나 때문에 다른 블록까지 버리지 않는다
    private static List<JsonNode> readJsonBlocks(String html) {
        var roots = new ArrayList<JsonNode>();
        for (var json : jsonBlocks(html)) {
            try {
                roots.add(JSON.readTree(json));
            } catch (JacksonException e) {
                // 다음 블록으로
            }
        }
        return roots;
    }

    private static JsonNode findLodging(JsonNode node) {
        if (node.isObject() && isLodging(node.path("@type"))) return node;
        if (!node.isObject() && !node.isArray()) return null;
        for (var child : node.values()) {
            var found = findLodging(child);
            if (found != null) return found;
        }
        return null;
    }

    private static boolean isLodging(JsonNode type) {
        if (type.isString()) return LODGING_TYPES.contains(type.stringValue());
        for (var each : type.values()) {
            if (each.isString() && LODGING_TYPES.contains(each.stringValue())) return true;
        }
        return false;
    }

    // 소개 글, 시설 이름("바베큐", "엘리베이터"), 침실·욕실 수("침실 3개")를 낱말 찾기용 한 줄로
    private static String lodgingHints(List<JsonNode> roots, JsonNode lodging) {
        var hints = new ArrayList<String>();
        hints.add(text(lodging, "description"));
        for (var feature : lodging.path("amenityFeature").values()) {
            var available = feature.path("value");
            if (available.isBoolean() && !available.booleanValue()) continue; // "value": false 는 없다는 뜻
            hints.add(text(feature, "name"));
        }
        // 에어비앤비처럼 침실 수가 숙소와 다른 블록(Accommodation)에 따로 있기도 해서 모든 블록에서 찾는다
        var bedrooms = findNumber(roots, "numberOfBedrooms");
        if (bedrooms != null) hints.add("침실 " + bedrooms + "개");
        var bathrooms = findNumber(roots, "numberOfBathroomsTotal");
        if (bathrooms != null) hints.add("욕실 " + bathrooms + "개");
        return String.join(" ", hints.stream().filter(Objects::nonNull).toList());
    }

    private static Integer findNumber(List<JsonNode> roots, String field) {
        for (var root : roots) {
            var value = root.findValue(field);
            if (value != null && value.isNumber()) return value.asInt();
        }
        return null;
    }

    // "image": "https://..." 이거나 ["https://...", ...] 이거나 { "url": "https://..." }
    private static String firstImage(JsonNode image) {
        if (image.isString()) return image.stringValue();
        if (image.isObject()) return text(image, "url");
        for (var each : image.values()) {
            var url = firstImage(each);
            if (url != null) return url;
        }
        return null;
    }

    private static String text(JsonNode node, String field) {
        var value = node.path(field);
        return value.isString() ? value.stringValue() : null;
    }

    // 같은 이름 태그가 여럿이면 처음 것. 키는 소문자로 모은다(og:Title 같은 대소문자 섞임)
    private static Map<String, String> readMeta(String html) {
        var meta = new HashMap<String, String>();
        var tags = META.matcher(html);
        while (tags.find()) {
            var tag = tags.group();
            var key = attr(tag, "property");
            if (key == null) key = attr(tag, "name");
            var content = attr(tag, "content");
            if (key != null && content != null) meta.putIfAbsent(key.toLowerCase(Locale.ROOT), content);
        }
        return meta;
    }

    private static String titleTag(String html) {
        var titleTag = TITLE.matcher(html);
        return titleTag.find() ? titleTag.group(1) : null;
    }

    private static String joinHints(String... parts) {
        var joined = String.join(" ", Arrays.stream(parts).filter(Objects::nonNull).map(LinkPreview::decode).toList());
        var hints = joined.strip();
        if (hints.isEmpty()) return null;
        return hints.length() > MAX_HINTS ? hints.substring(0, MAX_HINTS) : hints;
    }

    private static Socket openSocket(URI uri, InetAddress address) throws IOException {
        var https = "https".equals(uri.getScheme());
        var defaultPort = https ? 443 : 80;
        var port = (uri.getPort() != -1) ? uri.getPort() : defaultPort;
        var timeoutMs = (int) TIMEOUT.toMillis();
        var raw = new Socket();
        closeLater(raw);
        try {
            raw.connect(new InetSocketAddress(address, port), timeoutMs);
            raw.setSoTimeout(timeoutMs);
            if (!https) return raw;

            var factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
            var ssl = (SSLSocket) factory.createSocket(raw, uri.getHost(), port, true);
            var params = ssl.getSSLParameters();
            params.setEndpointIdentificationAlgorithm("HTTPS");
            if (!uri.getHost().startsWith("[")) {
                params.setServerNames(List.of(new SNIHostName(uri.getHost())));
            }
            ssl.setSSLParameters(params);
            ssl.startHandshake();
            return ssl;
        } catch (IOException | IllegalArgumentException e) {
            // 끝에 점이 붙은 주소(example.com.)는 SNIHostName 이 IllegalArgumentException 을 던진다
            raw.close();
            throw e;
        }
    }

    // 소켓 시간 제한은 한 바이트가 올 때마다 다시 세서, 한 바이트씩 천천히 보내는 서버가 요청 스레드를 끝없이 붙잡을 수 있다.
    // 연결·암호 맞추기·읽기를 다 합쳐 LIMIT 이 지나면 밖에서 소켓을 닫는다. 기다리던 쪽은 IOException 으로 풀려난다
    private static void closeLater(Socket socket) {
        CompletableFuture.delayedExecutor(LIMIT.toMillis(), TimeUnit.MILLISECONDS).execute(() -> {
            try {
                socket.close();
            } catch (IOException e) {
                // 이미 닫힌 소켓이면 할 일이 없다
            }
        });
    }

    // 머리글은 아스키라 바이트 그대로 읽고, 본문은 쪼개 보냄(chunked)을 풀고 머리글·<meta> 의 글자셋으로 읽는다.
    // 펜션 홈페이지는 아직 EUC-KR 이 많아 UTF-8 로만 읽으면 이름이 깨진다
    static HttpReply parseReply(byte[] raw) {
        var split = indexOf(raw, HEADER_END, 0);
        if (split < 0) return new HttpReply(0, null, "");

        var lines = new String(raw, 0, split, StandardCharsets.ISO_8859_1).split("\r\n");
        var status = parseStatus(lines[0].split(" ", 3));
        var location = header(lines, "location");
        var contentType = header(lines, "content-type");
        var body = Arrays.copyOfRange(raw, split + HEADER_END.length, raw.length);
        if ("chunked".equalsIgnoreCase(header(lines, "transfer-encoding"))) body = unchunk(body);
        return new HttpReply(status, location, new String(body, charsetOf(contentType, body)));
    }

    private static String header(String[] lines, String name) {
        for (var i = 1; i < lines.length; i++) {
            var colon = lines[i].indexOf(':');
            if (colon > 0 && lines[i].substring(0, colon).trim().equalsIgnoreCase(name)) {
                return lines[i].substring(colon + 1).trim();
            }
        }
        return null;
    }

    // 1a3\r\n<1a3 바이트>\r\n ... 0\r\n\r\n   읽다 만 끝 조각(MAX_BYTES 에서 잘림)은 있는 만큼만
    static byte[] unchunk(byte[] body) {
        var out = new ByteArrayOutputStream(body.length);
        var at = 0;
        while (at < body.length) {
            var lineEnd = indexOf(body, new byte[]{'\r', '\n'}, at);
            if (lineEnd < 0) break;
            var sizeText = new String(body, at, lineEnd - at, StandardCharsets.ISO_8859_1).split(";")[0].trim();
            int size;
            try {
                size = Integer.parseInt(sizeText, 16);
            } catch (NumberFormatException e) {
                break;
            }
            if (size <= 0) break;
            var start = lineEnd + 2;
            var length = Math.min(size, body.length - start);
            out.write(body, start, length);
            at = start + length + 2;   // size 로 더하면 7fffffff 같은 값에서 음수로 넘친다
        }
        return out.toByteArray();
    }

    // 머리글 charset → 본문 앞쪽 <meta charset> → UTF-8. EUC-KR 은 더 넓은 MS949 로 읽는다(똠·뷁 같은 글자)
    private static Charset charsetOf(String contentType, byte[] body) {
        var name = charsetName(contentType);
        if (name == null) {
            var head = new String(body, 0, Math.min(body.length, 4096), StandardCharsets.ISO_8859_1);
            name = charsetName(head);
        }
        if (name == null) return StandardCharsets.UTF_8;
        if (name.equalsIgnoreCase("euc-kr") || name.equalsIgnoreCase("ks_c_5601-1987")) name = "MS949";
        try {
            return Charset.forName(name);
        } catch (IllegalArgumentException e) {
            return StandardCharsets.UTF_8;
        }
    }

    private static String charsetName(String text) {
        if (text == null) return null;
        var found = CHARSET.matcher(text);
        return found.find() ? found.group(1) : null;
    }

    private static int indexOf(byte[] data, byte[] target, int from) {
        for (var i = from; i <= data.length - target.length; i++) {
            var same = true;
            for (var j = 0; j < target.length && same; j++) {
                same = data[i + j] == target[j];
            }
            if (same) return i;
        }
        return -1;
    }

    private static int parseStatus(String[] statusParts) {
        if (statusParts.length < 2) return 0;
        try {
            return Integer.parseInt(statusParts[1]);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static Pattern attrPattern(String name) {
        return Pattern.compile("\\b" + name + "\\s*=\\s*(\"([^\"]*)\"|'([^']*)')", Pattern.CASE_INSENSITIVE);
    }

    private static String attr(String tag, String name) {
        var matcher = ATTRS.get(name).matcher(tag);
        if (!matcher.find()) return null;
        return matcher.group(2) != null ? matcher.group(2) : matcher.group(3);
    }

    @SafeVarargs
    private static <T> T firstNonNull(T... values) {
        for (var value : values) {
            if (value != null) return value;
        }
        return null;
    }

    private static String clean(String text) {
        if (text == null) return null;
        var cleaned = decode(text).strip();
        if (cleaned.isEmpty()) return null;
        return cleaned.length() > MAX_TEXT ? cleaned.substring(0, MAX_TEXT) : cleaned;
    }

    // &amp; 같은 이름 꼴과 &#44032; &#xAC00; 같은 번호 꼴. 펜션 홈페이지 제목에 번호 꼴 한글이 자주 온다
    static String decode(String text) {
        var named = text.replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&nbsp;", " ");
        var numbers = NUMERIC_ENTITY.matcher(named);
        var decoded = numbers.replaceAll(found -> {
            var code = Integer.parseInt(found.group(2), found.group(1).isEmpty() ? 10 : 16);
            var valid = Character.isValidCodePoint(code) && code > 0;
            return valid ? Matcher.quoteReplacement(Character.toString(code)) : "";
        });
        return decoded.replace("&amp;", "&");
    }

    // 화면에 <img src> 로 넣으니 http(s) 만 남긴다. javascript:, data: 같은 것은 버린다
    private static String absoluteHttp(String url, URI base) {
        if (url == null || url.isBlank()) return null;
        try {
            var resolved = base.resolve(url.strip().replace("&amp;", "&"));
            var scheme = resolved.getScheme();
            return ("http".equals(scheme) || "https".equals(scheme)) ? resolved.toString() : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
