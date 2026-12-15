package com.tripmate.service;

import com.tripmate.component.ClaudeClient;
import com.tripmate.dto.SettleDto;
import com.tripmate.entity.ExpenseKind;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.Arrays;
import java.util.Base64;

// 영수증 사진에서 결제 금액·종류·가게 이름을 읽어 "먼저 낸 돈 적기" 칸을 채운다.
// 읽기만 하고 적지는 않는다. 사람이 숫자를 보고 "적기"를 눌러야 들어간다(AI 가 틀려도 돈이 잘못 나뉘지 않는다).
// 사진은 저장하지 않는다. 카드 번호 끝자리가 찍혀 있을 수 있어서 Claude 에 보내고 바로 버린다
@Service
public class SettlePhotoService {

    private static final int MAX_AMOUNT = 100_000_000;
    private static final int MAX_MEMO = 40;
    private static final String SYSTEM = """
            한국 영수증 사진에서 실제로 결제한 합계 금액(받을금액·결제금액·합계)을 원 단위 정수로 읽는다.
            부가세·공급가액·받은 돈·거스름돈이 아니라 낸 돈 합계다. 영수증이 아니거나 합계가 안 보이면 amount 는 0.
            kind: 숙박·펜션이면 STAY, 주유소·톨게이트·하이패스면 FUEL, 술만 샀으면 DRINK,
            식당·카페·마트·편의점 먹을거리면 FOOD, 그 밖은 OTHER.
            memo: 가게 이름만 20자 안으로. 카드 번호·승인 번호·전화번호·주소는 절대 넣지 않는다.
            """;

    private final ClaudeClient claude;
    private final JsonMapper jsonMapper;

    public SettlePhotoService(ClaudeClient claude, JsonMapper jsonMapper) {
        this.claude = claude;
        this.jsonMapper = jsonMapper;
    }

    public SettleDto.PhotoRead read(Long memberId, String jpegBase64) {
        if (!claude.enabled()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "사진 읽기가 꺼져 있어요. 금액을 직접 적어 주세요");
        }
        requireJpeg(jpegBase64);
        try {
            var reply = claude.send(memberId, request(jpegBase64));
            if ("refusal".equals(reply.path("stop_reason").asString())) return new SettleDto.PhotoRead(0, "OTHER", "");
            var read = jsonMapper.readValue(ClaudeClient.textOf(reply), SettleDto.PhotoRead.class);
            return tidy(read);
        } catch (RestClientException | JacksonException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "지금 사진을 못 읽어요. 금액을 직접 적어 주세요");
        }
    }

    // 화면이 사진을 줄여 JPEG 로 보낸다. 다른 파일이 오면 Claude 에 보내기 전에 400
    private static void requireJpeg(String base64) {
        try {
            var head = Base64.getDecoder().decode(base64.substring(0, Math.min(base64.length(), 8)));
            var jpeg = head.length >= 2 && head[0] == (byte) 0xFF && head[1] == (byte) 0xD8;
            if (!jpeg) throw new IllegalArgumentException();
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "JPEG 사진만 읽어요");
        }
    }

    // { "system": "...", "messages": [ { "role": "user", "content": [ 사진, "이 영수증을 읽어 줘" ] } ],
    //   "output_config": { "format": { "type": "json_schema", "schema": { amount, kind, memo } } } }
    private ObjectNode request(String jpegBase64) {
        var body = claude.newRequest();
        body.put("max_tokens", 1000);
        body.put("system", SYSTEM);
        var config = body.putObject("output_config");
        config.put("effort", "low");
        var format = config.putObject("format");
        format.put("type", "json_schema");
        format.set("schema", schema());

        var content = body.putArray("messages").addObject().put("role", "user").putArray("content");
        var image = content.addObject().put("type", "image").putObject("source");
        image.put("type", "base64");
        image.put("media_type", "image/jpeg");
        image.put("data", jpegBase64);
        content.addObject().put("type", "text").put("text", "이 영수증을 읽어 줘");
        return body;
    }

    private ObjectNode schema() {
        var schema = jsonMapper.createObjectNode();
        schema.put("type", "object");
        var properties = schema.putObject("properties");
        properties.putObject("amount").put("type", "integer");
        var kinds = properties.putObject("kind").put("type", "string").putArray("enum");
        Arrays.stream(ExpenseKind.values()).forEach(kind -> kinds.add(kind.name()));
        properties.putObject("memo").put("type", "string");
        schema.putArray("required").add("amount").add("kind").add("memo");
        schema.put("additionalProperties", false);
        return schema;
    }

    // 모델이 틀을 지켜도 값은 한 번 더 거른다. 돈은 적기 API 와 같은 범위, 종류는 모르면 기타
    private static SettleDto.PhotoRead tidy(SettleDto.PhotoRead read) {
        var amount = read.amount() < 1 || read.amount() > MAX_AMOUNT ? 0 : read.amount();
        var known = Arrays.stream(ExpenseKind.values()).anyMatch(kind -> kind.name().equals(read.kind()));
        var kind = known ? read.kind() : "OTHER";
        var memo = read.memo() == null ? "" : read.memo().strip();
        if (memo.length() > MAX_MEMO) memo = memo.substring(0, MAX_MEMO);
        return new SettleDto.PhotoRead(amount, kind, memo);
    }
}
