// 방 비서: 방 화면 오른쪽 아래 "물어보기" 단추로 여는 창. 이 방 정보만 읽고 답한다(AssistantService).
// 앞의 문답 3개를 같이 보내 "그럼 그 숙소는?" 같은 이어 묻기가 된다. 서버는 대화를 저장하지 않는다
var ASSISTANT_HISTORY = 3;
var ASSISTANT_SUGGESTIONS = [
  '내가 할 일 정리해 줘',
  '아직 설문 안 한 사람 누구야?',
  '우리한테 맞는 숙소는?',
  '나 얼마 보내면 돼?',
  '단톡에 보낼 준비 현황 공지 써 줘'
];

var assistantTurns = [];
var assistantBusy = false;

function assistantTripId() {
  return $('body').data('trip-id');
}

// GET: /api/trips/1/assistant  -> { "enabled": true }
function openAssistant() {
  $('#assistant').prop('hidden', false);
  $('#btn-assistant').attr('aria-expanded', true);
  $('#assistant-input').trigger('focus');
  if ($('#assistant').data('checked')) return;
  $('#assistant').data('checked', true);
  api('GET', '/api/trips/' + assistantTripId() + '/assistant').done(function (res) {
    $('#assistant-off').prop('hidden', res.enabled);
    $('#assistant-form, #assistant-chips').prop('hidden', !res.enabled);
  });
}

function closeAssistant() {
  $('#assistant').prop('hidden', true);
  $('#btn-assistant').attr('aria-expanded', false).trigger('focus');
}

// 답은 .text() 로만 넣는다(AI 글에 태그가 섞여도 그려지지 않게)
function addAssistantBubble(who, text) {
  var bubble = $('<div class="bubble">').addClass(who).text(text);
  if (who === 'ai') {
    $('<button type="button" class="link small">').text('복사').click(function () {
      copyAndTell(text, '답을 복사했어요.');
    }).appendTo($('<div>').appendTo(bubble));
  }
  $('#assistant-log').append(bubble).scrollTop($('#assistant-log')[0].scrollHeight);
  return bubble;
}

// POST: /api/trips/1/assistant  { "question": "...", "history": [{ "question": "...", "answer": "..." }] }
function askAssistant(question) {
  question = (question || '').trim();
  if (!question || assistantBusy) return;
  assistantBusy = true;
  $('#assistant-input').val('');
  $('#assistant-send').prop('disabled', true);
  addAssistantBubble('me', question);
  var waiting = addAssistantBubble('wait', '방 정보를 읽는 중…');
  api('POST', '/api/trips/' + assistantTripId() + '/assistant',
      { question: question, history: assistantTurns.slice(-ASSISTANT_HISTORY) })
    .done(function (res) {
      waiting.remove();
      if (!res.answer) { addAssistantBubble('wait', res.message); return; }
      addAssistantBubble('ai', res.answer);
      assistantTurns.push({ question: question, answer: res.answer.slice(0, 2000) });
    })
    .fail(function (xhr) {
      waiting.remove();
      addAssistantBubble('wait', xhr.status === 429 ? '오늘 많이 물었어요. 한 시간 뒤 다시 물어봐 주세요.'
          : '지금은 답하지 못했어요. 조금 뒤 다시 물어봐 주세요.');
    })
    .always(function () {
      assistantBusy = false;
      $('#assistant-send').prop('disabled', false);
    });
}

$(function () {
  if (!$('#assistant').length) return;
  ASSISTANT_SUGGESTIONS.forEach(function (text) {
    $('<button type="button" class="chip">').text(text).click(function () { askAssistant(text); })
      .appendTo('#assistant-chips');
  });
  $('#btn-assistant').click(function () {
    if ($('#assistant').prop('hidden')) openAssistant();
    else closeAssistant();
  });
  $('#assistant-close').click(closeAssistant);
  $('#assistant-form').on('submit', function (e) {
    e.preventDefault();
    askAssistant($('#assistant-input').val());
  });
  $(document).on('keydown', function (e) {
    if (e.key === 'Escape' && !$('#assistant').prop('hidden')) closeAssistant();
  });
});
