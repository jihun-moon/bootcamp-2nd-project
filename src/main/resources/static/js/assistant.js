// 방 비서: 방 화면 오른쪽 아래 "물어보기" 단추로 여는 창. 이 방 정보만 읽고 답한다(AssistantService).
// "고기 9만 6천 원 내가 냈어"처럼 시키면 칸을 다 채운 단추가 답 아래 뜨고, 사람이 눌러야 저장된다(runAssistantAction)
// 앞의 문답 3개를 같이 보내 "그럼 그 숙소는?" 같은 이어 묻기가 된다. 서버는 대화를 저장하지 않는다.
// 탭(개요·역할·숙소…)을 옮겨도 이어지게 대화는 이 브라우저 탭의 sessionStorage 에만 둔다
var ASSISTANT_HISTORY = 3;
var ASSISTANT_KEEP = 20;
var ASSISTANT_PHOTOS = 5;  // 한 번에 읽는 영수증 수
var LABEL_UNTIL = 40;      // 이만큼 내려가면 "물어보기" 글자를 접는다(px)
var LABEL_WIDTH = 160;     // 글자까지 편 폭(px)
// 지금 보는 탭에서 할 만한 말이 앞에 온다. start 가 있으면 바로 묻지 않고 입력칸에 첫마디만 넣어 이어 쓰게 한다
// 할 일은 어느 탭에서나 맨 앞이다. 답에 바로 끝내는 단추가 같이 온다. 그다음은 처음 온 사람이 찾는 쓰는 법
var ASSISTANT_TODO = '나 지금 뭐 하면 돼?';
var ASSISTANT_HOWTO = '이거 어떻게 쓰는 거야?';
var ASSISTANT_SUGGESTIONS = [{ text: '단톡에 보낼 준비 현황 공지 써 줘' }];
var ASSISTANT_TAB_SUGGESTIONS = {
  overview: [{ text: '설문 안 한 사람 콕 찔러 줘', survey: true }, { text: '낸 돈 적기', start: '내가 낸 돈: ' }],
  roles: [{ text: '내 역할은 뭘 하면 돼?' }, { text: '이 역할 할래요', start: '내가 맡을 역할: ' }],
  stays: [{ text: '우리한테 맞는 숙소는?' }, { text: '투표 안 한 사람 콕 찔러 줘' }],
  shopping: [{ text: '메모랑 목록 보고 우리 뭐 빠졌는지 알려 줘' }, { text: '메모에 추가', start: '메모에 적어 줘: ' }],
  receipt: [{ text: '나 얼마 보내면 돼?' }, { text: '돈 보냈어요', start: '돈 보냈어: ' }]
};

var assistantTurns = [];
var assistantBusy = false;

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

// "/trips/3/shopping" -> 'shopping', "/trips/3" -> 'overview'
function assistantTab() {
  return location.pathname.split('/')[3] || 'overview';
}

// 입력칸에 첫마디를 넣고 이어 쓰게 한다
function startAssistantSentence(start) {
  openAssistant();
  $('#assistant-input').val(start).trigger('input').trigger('focus');
}

// 화면 곳곳의 AI 단추. data-say 는 첫마디를 넣어 이어 쓰게 하고, data-ask 는 그 말로 바로 묻는다.
// AI 가 켜져 있을 때만 보인다(.ai-only). 눌러 보고 "꺼져 있어요"를 보는 것보다 낫다
function bindAiButtons() {
  if (!$('.ai-only').length) return;
  $('[data-say]').click(function () { startAssistantSentence($(this).data('say')); });
  $('[data-ask]').click(function () {
    openAssistant();
    askAssistant($(this).data('ask'));
  });
  api('GET', '/api/trips/' + assistantTripId() + '/assistant').done(function (res) {
    $('.ai-only').prop('hidden', !res.enabled);
  });
}

// 손가락 기기에서는 열자마자 자판이 올라와 창을 가리지 않게 입력칸에 바로 들어가지 않는다
function focusAssistantInput() {
  if (window.matchMedia('(pointer: fine)').matches) $('#assistant-input').trigger('focus');
}

// 물어보기 창은 새로 뜨는 것이 아니라 "물어보기" 단추가 그대로 커진 것이다. 창을 단추 자리만 보이게 오려 두고(clip-path)
// 넓혀 가고, 닫으면 다시 그 자리로 줄어든다. 창이 어디로 갔는지 보여서 다음에 다시 찾는다
var PANEL_OPEN_MS = 320;
var PANEL_CLOSE_MS = 220;
var PANEL_SHAPE = 'inset(-48px round 16px)';  // 다 열린 모양. 그림자가 잘리지 않게 창보다 넓게

function isAssistantOpen() {
  return $('#btn-assistant').attr('aria-expanded') === 'true';
}

// 글자는 맨 위에서만 편다. 내려가면 동그라미로 줄고, 맨 위라도 글자 자리에 누를 것이 있으면 펴지 않는다.
// 휴대폰은 처음 보는 개요에서만 편다. 다른 탭은 목록 글이 오른쪽 끝까지 와서 글을 덮는다
function foldLabel() {
  var button = $('#btn-assistant');
  var place = button[0].getBoundingClientRect();
  var atTop = window.scrollY <= LABEL_UNTIL;
  var covers = atTop && $('main :is(a, button, input, select)').toArray().some(function (control) {
    var rect = control.getBoundingClientRect();
    return rect.width && rect.right > place.right - LABEL_WIDTH && rect.top < place.bottom && rect.bottom > place.top;
  });
  var onList = PHONE_SHEET.matches && assistantTab() !== 'overview';
  button.toggleClass('compact', !atTop || covers || onList);
}

// 창 안에서 단추가 있는 자리. 예) 'inset(560px 0px 0px 300px round 22px)'
function buttonShape() {
  var panel = $('#assistant')[0].getBoundingClientRect();
  var button = $('#btn-assistant')[0].getBoundingClientRect();
  var gaps = [button.top - panel.top, panel.right - button.right,
    panel.bottom - button.bottom, button.left - panel.left];
  return 'inset(' + gaps.map(function (gap) { return Math.max(0, gap) + 'px'; }).join(' ') + ' round 22px)';
}

// 여는 중에 닫으면 처음부터가 아니라 지금 보이는 모양에서 되돌아간다
function morphAssistant(from, to, duration) {
  var panel = $('#assistant')[0];
  var running = panel.getAnimations({ subtree: true });
  var now = running.length ? getComputedStyle(panel).clipPath : from;
  running.forEach(function (animation) { animation.cancel(); });
  return panel.animate({ clipPath: [now, to] }, { duration: duration, easing: MOVE_EASE, fill: 'forwards' });
}

// 틀이 먼저 커지고 글은 조금 늦게 나타난다. 닫을 때는 글이 먼저 빠진다. 커지는 틀 안에서 글이 찌그러져 보이지 않는다
function fadeAssistantContent(show) {
  var shown = { opacity: 1, transform: 'none' };
  var away = { opacity: 0, transform: show ? 'translateY(8px)' : 'none' };
  $('#assistant').children().each(function () {
    this.animate(show ? [away, shown] : [shown, away],
      { duration: show ? 200 : 100, delay: show ? 60 : 0, easing: MOVE_EASE, fill: 'both' });
  });
}

function openAssistant() {
  if (isAssistantOpen()) return;
  $('#assistant, #assistant-scrim').removeClass('closing').prop('hidden', false);
  $('#assistant').css('transform', '');
  $('#btn-assistant').attr('aria-expanded', true);
  watchBackButton();
  if (!REDUCE_MOTION) {
    // 다 열리면 오려 둔 모양을 푼다
    morphAssistant(buttonShape(), PANEL_SHAPE, PANEL_OPEN_MS).onfinish = function () { this.cancel(); };
    fadeAssistantContent(true);
  }
  scrollAssistantToEnd();
  focusAssistantInput();
  if ($('#assistant').data('checked')) return;
  loadAssistantLeft().done(function (res) {
    $('#assistant').data('checked', true);   // 실패했으면 다음에 열 때 다시 묻는다
    $('#assistant-off').prop('hidden', res.enabled);
    $('#assistant-form, #assistant-chips').prop('hidden', !res.enabled);
    focusAssistantInput();   // 입력칸이 이제 보인다
  });
}

function closeAssistant() {
  if (!isAssistantOpen()) return;
  stopWatchingBack();
  $('#btn-assistant').attr('aria-expanded', false).trigger('focus');
  leave($('#assistant-scrim'), function () { $('#assistant-scrim').prop('hidden', true); });
  if (REDUCE_MOTION) {
    hideAssistant();
    return;
  }
  morphAssistant(PANEL_SHAPE, buttonShape(), PANEL_CLOSE_MS).onfinish = hideAssistant;
  fadeAssistantContent(false);
}

function hideAssistant() {
  var panel = $('#assistant').prop('hidden', true).css('transform', '');
  panel[0].getAnimations({ subtree: true }).forEach(function (animation) { animation.cancel(); });
}

// 손으로 끌어 내린 시트는 단추로 줄지 않고 끌던 방향 그대로 내려간다
function dropAssistant() {
  stopWatchingBack();
  $('#btn-assistant').attr('aria-expanded', false).trigger('focus');
  leave($('#assistant-scrim'), function () { $('#assistant-scrim').prop('hidden', true); });
  if (REDUCE_MOTION) {
    hideAssistant();
    return;
  }
  $('#assistant')[0].animate({ transform: 'translateY(100%)' },
    { duration: PANEL_CLOSE_MS, easing: MOVE_EASE, fill: 'forwards' }).onfinish = hideAssistant;
}

// 안드로이드의 뒤로 가기로도 창이 닫힌다. 안 받으면 창이 아니라 방 화면이 통째로 앞 쪽으로 넘어간다
var backWatcher = null;
function watchBackButton() {
  if (!window.CloseWatcher || !PHONE_SHEET.matches) return;
  backWatcher = new CloseWatcher();
  backWatcher.onclose = closeAssistant;
}

function stopWatchingBack() {
  if (backWatcher) backWatcher.destroy();
  backWatcher = null;
}

// GET: /api/trips/1/assistant  -> { "enabled": true, "left": 18, "perHour": 20, "doneToday": false }
// 영수증 사진과 여행 유형도 같은 횟수를 쓴다. 화면이 하나씩 빼지 않고 물을 때마다 서버에 다시 물어본다
function loadAssistantLeft() {
  return api('GET', '/api/trips/' + assistantTripId() + '/assistant').done(function (res) {
    if (res.enabled) showAssistantLeft(res);
  });
}

// 몇 번 남았는지 미리 보이면 한도에 걸려 놀라는 일이 준다. 많이 남았을 때는 굳이 숫자를 안 보인다
function showAssistantLeft(status) {
  var text = '단추를 누르기 전에는 저장 안 돼요';
  if (status.left <= 5) text = '이번 한 시간에 ' + status.left + '번 더 물을 수 있어요';
  if (status.left <= 0) text = '이번 한 시간은 다 물었어요. 조금 뒤 다시 열려요';
  if (status.doneToday) text = '오늘은 다 물었어요. 내일 다시 열려요';
  $('#assistant-left').text(text).toggleClass('few', status.left <= 5 || status.doneToday);
}

function scrollAssistantToEnd() {
  var log = $('#assistant-log')[0];
  log.scrollTop = log.scrollHeight;
}

// 답은 .text() 로만 넣는다(AI 글에 태그가 섞여도 그려지지 않게)
function addAssistantBubble(who, text) {
  var bubble = $('<div class="bubble">').addClass(who);
  if (who === 'ai') $('<span class="bubble-who">').text('AI 답').appendTo(bubble);
  $('<div class="bubble-text">').text(text).appendTo(bubble);
  if (who === 'ai') {
    var actions = $('<div class="bubble-actions">').appendTo(bubble);
    $('<button type="button" class="link small">').text('복사').click(function () {
      copyAndTell(text, '답을 복사했어요.');
    }).appendTo(actions);
    $('<button type="button" class="link small">').text('공유').click(function () {
      shareText(text, '답을 복사했어요. 단톡방에 붙여 넣어 주세요.');
    }).appendTo(actions);
  }
  $('#assistant-hello').prop('hidden', true);
  $('#assistant-new').prop('hidden', false);
  $('#assistant-log').append(bubble);
  scrollAssistantToEnd();
  return bubble;
}

// 긴 답이나 단추가 여럿인 답은 끝이 아니라 첫머리부터 읽게 답 위쪽에 맞춘다
function scrollToAnswer(bubble) {
  var log = $('#assistant-log')[0];
  log.scrollTo({ top: bubble[0].offsetTop - log.offsetTop, behavior: SCROLL_BEHAVIOR });
}

// 칸을 다 채운 저장 단추: { title: '쓴 돈 96,000원', detail: '식비 · 고기 · 재현 님이 냄', button: '저장', ... }
function addAssistantAction(action) {
  var opens = action.method === 'GET';   // 채팅에서 끝낼 수 없는 일은 그 화면을 연다
  var button = opens ? actionLink(action.button, '/trips/' + assistantTripId() + action.path, true)
    : $('<button type="button" class="btn primary">').text(action.button);
  var result = $('<p class="muted small" role="status">');
  var card = $('<div class="assistant-action">').data('action', action).append(
    $('<div>').append($('<strong>').text(action.title), $('<p class="muted small">').text(action.detail), result),
    button);
  // 탭을 옮겼다 와도 두 번 저장하지 않게, 한 것은 단추 없이 보인다
  if (action.done) showAssistantActionDone(card, action.done);
  if (!opens) {
    button.click(function () {
      if (action.method === 'CLICK') pressMenu(action);
      else runAssistantAction(action, card);
    });
  }
  $('#assistant-log').append(card);
}

// "글씨 크게 해 줘", "친구 어떻게 불러?"처럼 메뉴에 있는 일은 그 단추를 대신 누른다. 창이 가리지 않게 먼저 닫는다
function pressMenu(action) {
  closeAssistant();
  $(action.path).trigger('click');
}

function showAssistantActionDone(card, text) {
  card.find('button').remove();
  card.find('[role=status]').text('✓ ' + text);
}

// 평소 화면이 쓰는 저장 API 를 그대로 부른다. 방장만·본인만 같은 권한은 그 API 가 본다. 화면은 실시간 알림(SSE)으로 다시 그려진다
function runAssistantAction(action, card) {
  var button = card.find('button').prop('disabled', true);
  var saving = action.method === 'POST' && action.path === '/expenses' ? saveExpense(assistantTripId(), action.body)
    : api(action.method, '/api/trips/' + assistantTripId() + action.path, action.body);
  return saving
    .done(function (res) {
      // 콕은 한 시간 안에 이미 찌른 사람을 건너뛴다. 하나도 안 갔으면 갔다고 하지 않는다
      var nobody = action.path === '/nudges' && res.sent === 0 && !(res.talk && res.talk.sent);
      action.done = nobody ? '조금 전에 이미 알렸어요' : '됐어요';
      showAssistantActionDone(card, action.done);
      saveAssistantTurns();
      offerNextTodo();
    })
    .fail(function (xhr) {
      button.prop('disabled', false);
      card.find('[role=status]').text(whyNotSaved(xhr, action.path));
    });
}

function whyNotSaved(xhr, path) {
  if (!xhr) return '이미 적힌 돈이 있어서 적지 않았어요.';   // 확인창에서 취소
  if (xhr.status === 400 && path === '/expenses') return EXPENSES_FULL;
  if (xhr.status === 403) return '지금은 할 수 없는 일이에요. 방장에게 말해 주세요.';
  if (xhr.status === 409) return '이미 되어 있거나 그새 친구가 바꿨어요. 화면을 확인해 주세요.';
  if (xhr.status === 429 && path === '/members') return NAME_ONLY_FULL;
  if (xhr.status === 429) return '너무 자주 눌렀어요. 잠시 뒤에 다시 눌러 주세요.';
  return '저장하지 못했어요. 다시 눌러 주세요.';
}

// "25일부터 27일, 9시 합정역, 회비 10만 원"처럼 여러 일을 한 번에 시켰으면 하나씩 누르지 않게 한 번에 저장한다.
// 화면을 여는 단추와, 숙소 표처럼 하나만 골라야 하는 단추(같은 주소로 PUT)는 빼고 나머지만 저장한다
function offerSaveAll(actions) {
  var cards = $('#assistant-log .assistant-action').slice(-actions.length);
  var waiting = [];
  actions.forEach(function (action, i) {
    if (!action.done && canSaveTogether(action, actions)) waiting.push({ action: action, card: cards.eq(i) });
  });
  if (waiting.length < 2) return;
  var saveAll = $('<button type="button" class="btn primary" id="assistant-all">').text(waiting.length + '개 모두 저장')
    .click(function () {
      askBeforeUndoing(waiting).done(function () {
        saveAll.remove();
        saveInOrder(waiting.slice(), 0);
      });
    }).insertBefore(cards.first());  // 아래에 두면 휴대폰에서 넷을 다 내려야 보인다

  // 잘못 알아들은 것만 빼고 나머지를 한 번에 저장한다
  waiting.slice().forEach(function (item) {
    item.card.find('.btn').removeClass('primary');   // 채운 단추는 "모두 저장" 하나만
    dropButton(item.action.title).click(function () {
      waiting.splice(waiting.indexOf(item), 1);
      actions.splice(actions.indexOf(item.action), 1);
      saveAssistantTurns();
      item.card.remove();
      saveAll.text(waiting.length > 1 ? waiting.length + '개 모두 저장' : '저장').toggle(waiting.length > 0);
    }).appendTo(item.card);
  });
}

// 방 설정은 같은 방 한 줄을 고쳐서 한꺼번에 보내면 부딪친다(409). 앞의 것이 끝나면 다음 것을 보낸다.
// 그사이 × 로 뺐거나 따로 눌러 저장 중인 것은 건너뛴다
function saveInOrder(items, i) {
  if (i === items.length) return;
  var item = items[i];
  var saveNext = function () { saveInOrder(items, i + 1); };
  var removed = !document.contains(item.card[0]);
  var saving = item.card.find('.btn').prop('disabled');
  if (item.action.done || removed || saving) saveNext();
  else runAssistantAction(item.action, item.card).always(saveNext);
}

// 여러 단추 사이에 지우거나 되돌리는 것이 섞이면 못 보고 누르기 쉽다. 무엇인지 보이고 한 번 묻는다
var UNDOING_BUTTONS = ['삭제', '취소', '다시 추천받기'];

function askBeforeUndoing(items) {
  var lines = items.filter(function (item) { return UNDOING_BUTTONS.indexOf(item.action.button) >= 0; })
    .map(function (item) { return '· ' + item.action.title + ' (' + item.action.detail + ')'; });
  if (!lines.length) return $.when();
  return askConfirm('지우거나 되돌리는 것이 있어요.\n' + lines.join('\n') + '\n\n모두 저장할까요?', '모두 저장', true);
}

// 할 일을 물은 답은 하나씩 고르라고 준 단추라 묶지 않는다
function offerSaveTurn(turn) {
  if (turn.question !== ASSISTANT_TODO) offerSaveAll(turn.actions || []);
}

function dropButton(title) {
  return $('<button type="button" class="icon-btn" title="삭제">').attr('aria-label', title + ' 삭제').append(
    $('#assistant-close svg').clone());
}

function canSaveTogether(action, actions) {
  if (action.method === 'GET' || action.method === 'CLICK') return false;
  if (action.method === 'POST') return true;
  return actions.filter(function (other) {
    return other.method === action.method && other.path === action.path;
  }).length === 1;
}

// 하나를 끝내면 다시 칠 것 없이 다음 할 일로 이어진다
function offerNextTodo() {
  $('#assistant-next').remove();
  $('<button type="button" class="btn small" id="assistant-next">').text('다음 할 일 보기').click(function () {
    $(this).remove();
    askAssistant(ASSISTANT_TODO);
  }).appendTo('#assistant-log');
  scrollAssistantToEnd();
}

function addAssistantWaiting(reading) {
  var bubble = $('<div class="bubble wait" role="status">');
  $('<span class="typing" aria-hidden="true"><i></i><i></i><i></i></span>').appendTo(bubble);
  var text = $('<span>').text(reading + ' 읽는 중').appendTo(bubble);
  // 여러 일을 시키면 10초 넘게 걸린다. 멈춘 것으로 보이지 않게 한 번 바꿔 준다
  setTimeout(function () { text.text('하나씩 챙기는 중'); }, 5000);
  $('#assistant-log').append(bubble);
  scrollAssistantToEnd();
  return bubble;
}

function startNewAssistantChat() {
  assistantTurns = [];
  saveAssistantTurns();
  $('#assistant-log').find('.bubble, .assistant-action, #assistant-next, #assistant-all').remove();
  $('#assistant-hello').prop('hidden', false);
  $('#assistant-new').prop('hidden', true);
  focusAssistantInput();
}

// 429 는 한 시간 한도이거나 하루 한도다. 어느 쪽인지 서버에 물어 "조금 뒤"와 "내일"을 가려 말한다
function showAssistantError(xhr) {
  if (xhr.status !== 429) {
    addAssistantBubble('wait', '지금은 답하지 못했어요. 조금 뒤 다시 물어봐 주세요.');
    return;
  }
  loadAssistantLeft().done(function (res) {
    addAssistantBubble('wait', res.doneToday ? '오늘 물어볼 수 있는 양을 다 썼어요. 내일 다시 물어봐 주세요.'
      : '이번 한 시간은 다 물었어요. 조금 뒤 다시 물어봐 주세요.');
  });
}

// 서버에는 말과, 단추를 눌렀는지만 보낸다
function assistantHistory() {
  return assistantTurns.slice(-ASSISTANT_HISTORY).map(function (turn) {
    var marks = (turn.actions || []).map(assistantActionMark).join('');
    return { question: turn.question, answer: turn.answer.slice(0, 2000 - marks.length) + marks };
  });
}

// 단추를 이미 눌렀는지 같이 보낸다. 안 보내면 AI 가 저장한 돈을 다시 적으라고 단추를 또 띄워 두 번 적힌다.
// 무엇이 적힌 단추인지도 보내야 "그거 민지랑 둘이 나눠" 하고 이어 말할 수 있다. 서버 한도(2000자)에 맞게 줄인다
function assistantActionMark(action) {
  var what = action.title.slice(0, 40) + ' (' + action.detail.slice(0, 60) + ')';
  return '\n[단추 ' + what + ': ' + (action.done ? '눌러서 저장됨' : '아직 안 누름') + ']';
}

// POST: /api/trips/1/assistant  { "question": "...", "history": [{ "question": "...", "answer": "..." }] }
function askAssistant(question) {
  question = (question || '').trim();
  if (!question || assistantBusy) return;
  var waiting = startAssistantTurn(question, '방 정보를');
  sendAssistantQuestion(question, waiting);
}

function startAssistantTurn(question, reading) {
  assistantBusy = true;
  $('#assistant-all, #assistant-next').remove();  // 앞 답의 것이 남아 있으면 무엇을 저장하는지 헷갈린다
  $('#assistant-input').val('').trigger('input');
  // 방금 누른 말 단추가 숨으면 초점이 사라져 Esc 가 안 듣는다. 창으로 옮겨 둔다
  $('#assistant').trigger('focus');
  // 답을 기다리는 동안 새 대화를 열면 앞 질문의 답이 새 대화에 뜬다
  $('#assistant-new, #assistant-photo').prop('disabled', true);
  addAssistantBubble('me', question);
  return addAssistantWaiting(reading);
}

function endAssistantTurn() {
  assistantBusy = false;
  $('#assistant-new, #assistant-photo').prop('disabled', false);
  $('#assistant-input').trigger('input');
  focusAssistantInput();
}

// showInstead 는 답을 못 받았을 때 오류 대신 보일 것(벌써 읽어 둔 영수증)
function sendAssistantQuestion(question, waiting, showInstead) {
  api('POST', '/api/trips/' + assistantTripId() + '/assistant',
      { question: question, history: assistantHistory() })
    .done(function (res) {
      waiting.remove();
      if (res.answer) showAssistantAnswer(question, res.answer, res.actions);
      else if (showInstead) showInstead();
      else addAssistantBubble('wait', res.message);
      loadAssistantLeft();
    })
    .fail(function (xhr) {
      waiting.remove();
      if (showInstead) showInstead();
      else showAssistantError(xhr);
      loadAssistantLeft();   // 답을 못 받은 질문도 한 번으로 센다
    })
    .always(endAssistantTurn);
}

function showAssistantAnswer(question, answer, actions) {
  removeReplacedActions(actions);
  var bubble = addAssistantBubble('ai', answer);
  actions.forEach(addAssistantAction);
  var turn = { question: question, answer: answer.slice(0, 2000), actions: actions };
  offerSaveTurn(turn);
  scrollToAnswer(bubble);
  assistantTurns.push(turn);
  saveAssistantTurns();
}

// "아까 그 영수증은 민지랑 둘이 나눠"처럼 고쳐 말하면 같은 일의 새 단추가 온다. 앞의 안 누른 단추를 두면 둘 다 눌러 두 번 적힌다
function removeReplacedActions(actions) {
  assistantTurns.forEach(function (turn) {
    turn.actions = (turn.actions || []).filter(function (old) {
      return old.done || !actions.some(function (action) { return isSameAction(old, action); });
    });
  });
  $('#assistant-log .assistant-action').each(function () {
    var old = $(this).data('action');
    if (!old.done && actions.some(function (action) { return isSameAction(old, action); })) $(this).remove();
  });
}

function isSameAction(old, action) {
  return old.method === action.method && old.path === action.path && old.title === action.title;
}

// 영수증 사진: 고르자마자 한꺼번에 읽어 "저장" 단추로 띄운다. 입력칸에 쓰던 말("민지랑 둘이 먹었어")이 있으면
// 읽은 금액과 그 말을 같이 물어 나눌 사람까지 맞춘다. 사진은 서버도 저장하지 않는다(SettlePhotoService)
async function readAssistantPhotos(files) {
  var photos = $.makeArray(files).filter(function (file) { return file.type.indexOf('image/') === 0; });
  if (!photos.length || assistantBusy) return;
  photos = photos.slice(0, ASSISTANT_PHOTOS);
  var words = $('#assistant-input').val().trim();
  var label = '영수증 사진 ' + photos.length + '장';
  var waiting = startAssistantTurn(words ? label + '\n' + words : label, '영수증을');

  var trip = await api('GET', '/api/trips/' + assistantTripId()).catch(function () { return {}; });
  var reads = await Promise.all(photos.map(readAssistantPhoto));
  var actions = [];
  reads.filter(function (read) { return read.amount; }).forEach(function (read) {
    actions = actions.concat(photoActions(read, trip));
  });
  var readCount = reads.filter(function (read) { return read.amount; }).length;
  if (words && actions.length) {
    var lines = actions.map(function (action) { return action.title + '(' + action.detail + ')'; });
    var question = ('내 영수증에서 읽은 돈: ' + lines.join(', ') + '. ' + words).slice(0, 1000);
    sendAssistantQuestion(question, waiting, function () {
      showAssistantAnswer(label, '금액은 읽었어요. 같이 적은 말은 아직 못 봐서, 지금 누르면 다 같이 나눠요.', actions);
    });
    return;
  }
  waiting.remove();
  var limited = reads.some(function (read) { return read.limited; });
  showAssistantAnswer(label, photoAnswer(readCount, photos.length, limited), actions);
  loadAssistantLeft();
  endAssistantTurn();
}

// 한 장을 못 읽어도 나머지는 살린다
// POST: /api/trips/1/expenses/photo  { "image": "/9j/4AAQ..." } -> { "amount": 64000, "kind": "FUEL", ... }
function readAssistantPhoto(file) {
  return shrinkPhoto(file).then(function (image) {
    return api('POST', '/api/trips/' + assistantTripId() + '/expenses/photo', { image: image });
  }).then(null, function (xhr) { return $.when({ amount: 0, limited: xhr.status === 429 }); });
}

function photoAnswer(readCount, photoCount, limited) {
  if (!readCount && limited) return '지금은 사진을 더 못 읽어요. 나중에 다시 올리거나 정산에 직접 적어 주세요.';
  if (!readCount) return '사진에서 금액을 못 읽었어요. "고기 9만 원 내가 냈어"처럼 말해 주시면 적어 드릴게요.';
  var missed = photoCount - readCount;
  return (missed ? missed + '장은 못 읽었어요. 나머지 금액이' : '금액이') + ' 맞는지 보고 눌러 주세요. '
    + '몇 명만 나눌 돈이면 "민지랑 둘이"처럼 말해 주세요.';
}

// 술값은 마신 사람끼리 나누는 방이면 술을 떼어 단추 둘로 만든다
function photoActions(read, trip) {
  var drink = trip.rules && trip.rules.drinksSeparate && read.kind !== 'DRINK' ? read.drinkAmount : 0;
  if (!drink || drink >= read.amount) return [photoAction(read, trip)];
  return [photoAction($.extend({}, read, { amount: read.amount - drink }), trip),
    photoAction($.extend({}, read, { kind: 'DRINK', amount: drink, detail: '' }), trip)];
}

// 여행 중이면 오늘 쓴 돈으로 적는다(AssistantActions.spentToday 와 같은 규칙)
function photoAction(read, trip) {
  var now = isoDate(today());
  var onTrip = trip.startDate && trip.startDate <= now && now <= trip.endDate;
  var spentOn = onTrip && read.kind !== 'STAY' ? now : null;
  var kind = SETTLE_KINDS.find(function (each) { return each[0] === read.kind; })[1];
  var detail = [kind, read.memo, '내가 냄'].filter(Boolean).join(' · ') + (read.detail ? '\n' + read.detail : '');
  return { title: '쓴 돈 ' + won(read.amount), detail: detail,
    button: '저장', method: 'POST', path: '/expenses',
    body: { kind: read.kind, memo: read.memo, amount: read.amount, sharerIds: null, spentOn: spentOn,
      detail: read.detail || null } };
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
  var tabChips = ASSISTANT_TAB_SUGGESTIONS[assistantTab()] || [];
  var always = [{ text: ASSISTANT_TODO }, { text: ASSISTANT_HOWTO }];
  always.concat(tabChips, ASSISTANT_SUGGESTIONS).forEach(function (chip) {
    // 혼자나 둘이 가는 방이면 loadTrip 이 설문 이야기를 숨긴다
    $('<button type="button" class="chip">').text(chip.text).toggleClass('for-survey', !!chip.survey)
      .click(function () {
        if (chip.start) startAssistantSentence(chip.start);
        else askAssistant(chip.text);
      }).appendTo('#assistant-chips');
  });
  assistantTurns = loadAssistantTurns();
  assistantTurns.forEach(function (turn) {
    addAssistantBubble('me', turn.question);
    addAssistantBubble('ai', turn.answer);
    (turn.actions || []).forEach(addAssistantAction);
  });
  // 저장하기 전에 탭을 옮겼다 와도 마지막 답의 "모두 저장"이 그대로 있다
  if (assistantTurns.length) offerSaveTurn(assistantTurns[assistantTurns.length - 1]);
  $('#btn-assistant').click(function () {
    if (isAssistantOpen()) closeAssistant();
    else openAssistant();
  });
  $('#assistant-close, #assistant-scrim').click(closeAssistant);
  // PC 는 어두운 바탕이 없어 창 바깥 아무 데나 누르면 닫는다. 누르는 사이 사라진 단추(말 단추)는 바깥으로 치지 않는다
  $(document).on('click', function (e) {
    var openers = '#assistant, #btn-assistant, .confirm-dialog, [data-say], [data-ask]';
    var inside = !document.contains(e.target) || $(e.target).closest(openers).length;
    if (!inside && isAssistantOpen()) closeAssistant();
  });
  bindAiButtons();
  bindSwipeDown($('#assistant'), dropAssistant);
  // 뒤의 어두운 바탕을 밀어도 뒤 화면이 따라 움직이지 않게
  $('#assistant-scrim').on('touchmove', function (e) { e.preventDefault(); });
  // 휴대폰은 아래로 읽는 동안 아예 비킨다
  $(window).on('scroll resize', foldLabel);
  $(document).on('ajaxStop', foldLabel);   // 화면이 다 그려져야 아래에 무엇이 있는지 안다
  onReading(function (reading) { $('#btn-assistant').toggleClass('reading', reading); });
  $('#assistant-new').click(startNewAssistantChat);
  $('#assistant-input').on('input', onAssistantInput).on('keydown', function (e) {
    // 엔터는 보내기, Shift+엔터는 줄바꿈. 한글 조합 중 엔터는 글자 확정이라 보내지 않는다
    if (e.key === 'Enter' && !e.shiftKey && !e.originalEvent.isComposing) {
      e.preventDefault();
      askAssistant($(this).val());
    }
  });
  $('#assistant-photo').click(function () { $('#assistant-photo-file').click(); });
  $('#assistant-photo-file').on('change', function () {
    readAssistantPhotos(this.files);
    this.value = '';   // 같은 사진을 다시 골라도 change 가 뜨게
  });
  // PC 는 캡처를 바로 붙여 넣는다. 글을 붙여 넣을 때는 사진이 없어 그냥 지나간다
  $('#assistant-input').on('paste', function (e) { readAssistantPhotos(e.originalEvent.clipboardData.files); });
  $('#assistant-form').on('submit', function (e) {
    e.preventDefault();
    askAssistant($('#assistant-input').val());
  });
});
