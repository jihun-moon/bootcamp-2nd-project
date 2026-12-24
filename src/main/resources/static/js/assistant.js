// 방 비서: 방 화면 오른쪽 아래 "물어보기" 단추로 여는 창. 이 방 정보만 읽고 답한다(AssistantService).
// 앞의 문답 3개를 같이 보내 "그럼 그 숙소는?" 같은 이어 묻기가 된다. 서버는 대화를 저장하지 않는다.
// 탭(개요·역할·숙소…)을 옮겨도 이어지게 대화는 이 브라우저 탭의 sessionStorage 에만 둔다
var ASSISTANT_HISTORY = 3;
var ASSISTANT_KEEP = 20;
var ASSISTANT_SUGGESTIONS = [
  '내가 할 일 정리해 줘',
  '아직 설문 안 한 사람 누구야?',
  '우리한테 맞는 숙소는?',
  '나 얼마 보내면 돼?',
  '단톡에 보낼 준비 현황 공지 써 줘'
];

var assistantTurns = [];
var assistantBusy = false;
var assistantLeft = null;

function assistantTripId() {
  return $('body').data('trip-id');
}

function assistantKey() {
  return 'assistant:' + assistantTripId();
}

function loadAssistantTurns() {
  try { return JSON.parse(sessionStorage.getItem(assistantKey())) || []; } catch (e) { return []; }
}

function saveAssistantTurns() {
  try {
    sessionStorage.setItem(assistantKey(), JSON.stringify(assistantTurns.slice(-ASSISTANT_KEEP)));
  } catch (e) { /* 저장 못 해도 이 화면 안에서는 이어진다 */ }
}

// 손가락 기기에서는 열자마자 자판이 올라와 창을 가리지 않게 입력칸에 바로 들어가지 않는다
function focusAssistantInput() {
  if (window.matchMedia('(pointer: fine)').matches) $('#assistant-input').trigger('focus');
}

// GET: /api/trips/1/assistant  -> { "enabled": true, "left": 18, "perHour": 20 }
function openAssistant() {
  $('#assistant, #assistant-scrim').prop('hidden', false);
  $('#btn-assistant').attr('aria-expanded', true);
  scrollAssistantToEnd();
  focusAssistantInput();
  if ($('#assistant').data('checked')) return;
  api('GET', '/api/trips/' + assistantTripId() + '/assistant').done(function (res) {
    $('#assistant').data('checked', true);   // 실패했으면 다음에 열 때 다시 묻는다
    $('#assistant-off').prop('hidden', res.enabled);
    $('#assistant-form, #assistant-chips').prop('hidden', !res.enabled);
    if (res.enabled) showAssistantLeft(res.left);
  });
}

// 닫는 움직임(.closing)이 끝난 뒤 숨긴다. 움직임 줄이기면 바로 숨긴다
function closeAssistant() {
  var panes = $('#assistant, #assistant-scrim');
  $('#btn-assistant').attr('aria-expanded', false).trigger('focus');
  if (REDUCE_MOTION) {
    panes.prop('hidden', true);
    $('#assistant').css('transform', '');
    return;
  }
  panes.addClass('closing');
  setTimeout(function () {
    panes.prop('hidden', true).removeClass('closing');
    $('#assistant').css('transform', '');
  }, 200);
}

// 휴대폰 시트: 손잡이·머리를 잡고 아래로 90px 넘게 끌면 닫고, 덜 끌면 제자리로 돌아간다
var SHEET_CLOSE_PX = 90;
function bindSheetDrag() {
  var sheet = $('#assistant');
  var startY = null;
  sheet.on('touchstart', '.assistant-grab, .assistant-head', function (e) {
    if ($(e.target).closest('button').length) return;
    startY = e.originalEvent.touches[0].clientY;
    sheet.addClass('dragging');
  });
  sheet.on('touchmove', function (e) {
    if (startY === null) return;
    var down = Math.max(0, e.originalEvent.touches[0].clientY - startY);
    sheet.css('transform', 'translateY(' + down + 'px)');
  });
  sheet.on('touchend touchcancel', function (e) {
    if (startY === null) return;
    var down = e.originalEvent.changedTouches[0].clientY - startY;
    startY = null;
    sheet.removeClass('dragging');
    if (down > SHEET_CLOSE_PX) {
      closeAssistant();
      return;
    }
    // 덜 끌었으면 손을 뗀 자리에서 제자리로 미끄러져 돌아간다(바로 옮기면 끊겨 보인다)
    sheet.css({ transition: 'transform 200ms cubic-bezier(0.2, 0.8, 0.2, 1)', transform: '' });
    setTimeout(function () { sheet.css('transition', ''); }, 200);
  });
}

// 아래로 읽는 동안 "물어보기"를 동그라미로 접고, 위로 올리거나 맨 위 근처면 다시 편다
var FAB_FOLD_AFTER = 160;
function bindFabFold() {
  var fab = $('#btn-assistant');
  var lastY = window.scrollY;
  var queued = false;
  $(window).on('scroll', function () {
    if (queued) return;
    queued = true;
    requestAnimationFrame(function () {
      queued = false;
      var scrollY = window.scrollY;
      if (Math.abs(scrollY - lastY) < 6) return;
      fab.toggleClass('compact', scrollY > lastY && scrollY > FAB_FOLD_AFTER);
      lastY = scrollY;
    });
  });
}

// 몇 번 남았는지 미리 보이면 한도에 걸려 놀라는 일이 준다. 많이 남았을 때는 굳이 숫자를 안 보인다
function showAssistantLeft(left) {
  assistantLeft = left;
  var text = left > 5 ? '이 방 정보만 읽고 답해요'
      : left > 0 ? '이번 한 시간에 ' + left + '번 더 물을 수 있어요'
      : '이번 한 시간은 다 물었어요. 조금 뒤 다시 열려요';
  $('#assistant-left').text(text);
}

function scrollAssistantToEnd() {
  var log = $('#assistant-log')[0];
  log.scrollTop = log.scrollHeight;
}

// 답은 .text() 로만 넣는다(AI 글에 태그가 섞여도 그려지지 않게)
function addAssistantBubble(who, text) {
  var bubble = $('<div class="bubble">').addClass(who);
  if (who === 'ai') $('<span class="bubble-who">').text('방 비서').appendTo(bubble);
  $('<div class="bubble-text">').text(text).appendTo(bubble);
  if (who === 'ai') {
    var actions = $('<div class="bubble-actions">').appendTo(bubble);
    $('<button type="button" class="link small">').text('복사').click(function () {
      copyAndTell(text, '답을 복사했어요.');
    }).appendTo(actions);
    $('<button type="button" class="link small">').text('단톡에 보내기').click(function () {
      shareText(text, '답을 복사했어요. 단톡방에 붙여 넣어 주세요.');
    }).appendTo(actions);
  }
  $('#assistant-hello').prop('hidden', true);
  $('#assistant-new').prop('hidden', false);
  $('#assistant-log').append(bubble);
  // 긴 답은 끝이 아니라 첫머리부터 읽게 답 위쪽에 맞춘다
  if (who === 'ai') $('#assistant-log')[0].scrollTop = bubble[0].offsetTop - $('#assistant-log')[0].offsetTop;
  else scrollAssistantToEnd();
  return bubble;
}

function addAssistantWaiting() {
  var bubble = $('<div class="bubble wait" role="status">');
  $('<span class="typing" aria-hidden="true"><i></i><i></i><i></i></span>').appendTo(bubble);
  $('<span>').text('방 정보를 읽는 중').appendTo(bubble);
  $('#assistant-log').append(bubble);
  scrollAssistantToEnd();
  return bubble;
}

function startNewAssistantChat() {
  assistantTurns = [];
  saveAssistantTurns();
  $('#assistant-log .bubble').remove();
  $('#assistant-hello').prop('hidden', false);
  $('#assistant-new').prop('hidden', true);
  focusAssistantInput();
}

// 429 는 둘이다. 한 사람의 한 시간 한도면 남은 수가 0, 아니면 서버 전체의 하루 한도
function assistantErrorText(xhr) {
  if (xhr.status !== 429) return '지금은 답하지 못했어요. 조금 뒤 다시 물어봐 주세요.';
  if (assistantLeft !== null && assistantLeft <= 1) {
    showAssistantLeft(0);
    return '이번 한 시간은 다 물었어요. 조금 뒤 다시 물어봐 주세요.';
  }
  return '오늘은 방 비서가 쉬어요(하루에 쓸 수 있는 양을 다 썼어요). 내일 다시 물어봐 주세요.';
}

// POST: /api/trips/1/assistant  { "question": "...", "history": [{ "question": "...", "answer": "..." }] }
function askAssistant(question) {
  question = (question || '').trim();
  if (!question || assistantBusy) return;
  assistantBusy = true;
  $('#assistant-input').val('').trigger('input');
  $('#assistant-chips .chip').prop('disabled', true);
  addAssistantBubble('me', question);
  var waiting = addAssistantWaiting();
  api('POST', '/api/trips/' + assistantTripId() + '/assistant',
      { question: question, history: assistantTurns.slice(-ASSISTANT_HISTORY) })
    .done(function (res) {
      waiting.remove();
      if (!res.answer) { addAssistantBubble('wait', res.message); return; }
      addAssistantBubble('ai', res.answer);
      assistantTurns.push({ question: question, answer: res.answer.slice(0, 2000) });
      saveAssistantTurns();
      if (assistantLeft !== null) showAssistantLeft(assistantLeft - 1);
    })
    .fail(function (xhr) {
      waiting.remove();
      addAssistantBubble('wait', assistantErrorText(xhr));
    })
    .always(function () {
      assistantBusy = false;
      $('#assistant-chips .chip').prop('disabled', false);
      $('#assistant-input').trigger('input');
      focusAssistantInput();
    });
}

// 입력칸은 쓰는 만큼 4줄(120px)까지 늘고, 빈 칸이면 묻기 단추를 잠근다
function onAssistantInput() {
  var input = $('#assistant-input');
  // scrollHeight 는 위아래 테두리(1px 씩)를 빼고 재서 더해 준다. 안 더하면 한 줄에도 스크롤 막대가 생긴다
  input.css('height', 'auto').css('height', Math.min(input[0].scrollHeight + 2, 120) + 'px');
  $('#assistant-send').prop('disabled', !input.val().trim() || assistantBusy);
}

$(function () {
  if (!$('#assistant').length) return;
  ASSISTANT_SUGGESTIONS.forEach(function (text) {
    $('<button type="button" class="chip">').text(text).click(function () { askAssistant(text); })
      .appendTo('#assistant-chips');
  });
  assistantTurns = loadAssistantTurns();
  assistantTurns.forEach(function (turn) {
    addAssistantBubble('me', turn.question);
    addAssistantBubble('ai', turn.answer);
  });
  $('#btn-assistant').click(function () {
    if ($('#assistant').prop('hidden')) openAssistant();
    else closeAssistant();
  });
  $('#assistant-close, #assistant-scrim').click(closeAssistant);
  bindSheetDrag();
  bindFabFold();
  $('#assistant-new').click(startNewAssistantChat);
  $('#assistant-input').on('input', onAssistantInput).on('keydown', function (e) {
    // 엔터는 보내기, Shift+엔터는 줄바꿈. 한글 조합 중 엔터는 글자 확정이라 보내지 않는다
    if (e.key === 'Enter' && !e.shiftKey && !e.originalEvent.isComposing) {
      e.preventDefault();
      askAssistant($(this).val());
    }
  });
  $('#assistant-form').on('submit', function (e) {
    e.preventDefault();
    askAssistant($('#assistant-input').val());
  });
  $(document).on('keydown', function (e) {
    if (e.key === 'Escape' && !$('#assistant').prop('hidden')) closeAssistant();
  });
});
