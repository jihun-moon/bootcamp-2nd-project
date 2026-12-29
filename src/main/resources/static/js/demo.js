// 체험 방: 탭 바꾸기와, 하준이 되어 다섯 가지를 해 보는 아래 안내. 방 안의 단추는 demo-room.js
// 안내 차례. target 은 그 일을 하는 단추, did 는 demo-room.js 가 알려 주는 이름
var MISSIONS = [
  { did: 'vote', tab: 'stays', target: '[data-vote]', ask: '마음에 드는 숙소에 한 표 던져 보세요', go: '숙소 보기' },
  { did: 'claim', tab: 'shopping', list: 'bring', target: '[data-claim]', ask: '같이 쓸 것 하나만 챙겨 보세요', go: '챙겨 갈 것 보기' },
  { did: 'poke', tab: 'overview', target: '[data-poke]', ask: '회비 안 낸 시우를 콕 찔러 보세요', go: '시우 찌르기' },
  { did: 'eve', tab: 'overview', target: '.ov-cars', ask: '출발 전날 저녁이에요. 카톡이 왔네요', go: '카톡 보기' },
  { did: 'received', tab: 'receipt', target: '[data-received]', ask: '다녀왔어요. 도윤이한테 돈 받았으면 눌러요', go: '정산 보기' }
];
var missionsDone = [];

// 예시 숙소 자리(가평 안 아무 데나 고른 곳). 이름표는 실제 방처럼 1인 값이다
var DEMO_STAYS = [
  { card: 'stay-forest', title: '숲속 독채 펜션', label: '1인 8만원', x: 127.4302, y: 37.8016 },
  { card: 'stay-river', title: '강변 온수풀 풀빌라', label: '1인 10.3만원', x: 127.5231, y: 37.7624 },
  { card: 'stay-valley', title: '계곡 앞 민박', label: '1인 4.5만원', x: 127.4875, y: 37.9147 }
];
// 차 지도도 실제 방처럼 모이는 곳과 도착지를 찍는다. 길 선은 서버가 재 줘야 나와서 여기서는 그리지 않는다
var DEMO_STOPS = [
  { label: '모이는 곳 · 재현 차', x: 126.9139, y: 37.5496 },
  { label: '민지 차', x: 126.9999, y: 37.2660 }
];
var DEMO_GOAL = { label: '가평', x: 127.5096, y: 37.8315 };
var mapDrawn = false;

function drawDemoCars() {
  loadKakaoMap().done(function () {
    var box = $('#car-map').prop('hidden', false);
    $('#cars-card').addClass('has-map'); // 지도가 나오면 선 그림은 접는다
    drawPlaces(box[0], DEMO_STOPS, DEMO_GOAL);
  });
}


// 숨은 탭에서 그리면 지도 크기가 0 이라 숙소 탭을 처음 열 때 그린다. 지도를 못 받으면 카드만 남는다
function drawDemoMap() {
  if (mapDrawn) return;
  mapDrawn = true;
  loadKakaoMap().done(function () {
    var box = $('#stay-map').prop('hidden', false);
    drawPlaces(box[0], DEMO_STAYS.map(function (stay) {
      return $.extend({ pick: function () { showDemoStay(stay.card); } }, stay);
    }), null);
  });
}

function showDemoStay(cardId) {
  var show = function () {
    var card = $('#' + cardId);
    card[0].scrollIntoView({ block: 'center', behavior: SCROLL_BEHAVIOR });
    delight(card);
  };
  if (!$('#stay-map').hasClass('big')) return show();
  $(window).one('popstate', function () { requestAnimationFrame(show); }); // 큰 지도를 닫은 다음에
  history.back();
}

function showTab(name) {
  $('.tab').each(function () {
    var on = this.dataset.tab === name;
    $(this).toggleClass('active', on).attr('aria-selected', on);
  });
  $('[data-panel]').each(function () { this.hidden = this.dataset.panel !== name; });
  window.scrollTo(0, 0);
  if (name === 'stays') drawDemoMap();
}

function nextMission() {
  return MISSIONS.find(function (mission) { return missionsDone.indexOf(mission.did) < 0; });
}

function renderGuide() {
  var mission = nextMission();
  $('#guide-dots').children().each(function (i) { $(this).toggleClass('on', i < missionsDone.length); });
  $('.guide-target').removeClass('guide-target');
  $('#guide-go').prop('hidden', !mission);
  $('#guide-start').prop('hidden', !!mission);
  if (!mission) {
    $('#guide-ask').text('다 해 봤어요! 진짜 방에서는 친구들 화면도 바로 바뀌어요');
    return;
  }
  $('#guide-ask').text(mission.ask);
  $('#guide-go').text(mission.go);
}

// 그 탭을 열고 눌러 볼 단추를 화면 가운데로. 단추 둘레가 퍼지며 "여기"를 알린다
function goToMission() {
  var mission = nextMission();
  showTab(mission.tab);
  if (mission.list) showDemoList($('.demo-room'), mission.list);
  var target = $('.demo-room').find(mission.target).filter(':visible').first();
  if (!target.length) return;
  target[0].scrollIntoView({ block: 'center', behavior: SCROLL_BEHAVIOR });
  if (mission.did === 'eve') demoEve($('.demo-room'));
  else target.addClass('guide-target');
}

function finishMission(did) {
  var isMission = MISSIONS.some(function (mission) { return mission.did === did; });
  if (!isMission || missionsDone.indexOf(did) >= 0) return;
  missionsDone.push(did);
  renderGuide();
  $('#demo-guide').removeClass('tucked');
  restartAnimation($('#demo-guide')[0], 'cheer');
}

$(function () {
  countVisit('DEMO');
  var room = $('.demo-room');
  bindDemoRoom(room);
  whenSeen(document.getElementById('cars-card'), drawDemoCars);
  room.on('demo:did', function (e, what, message, undo) {
    showToast(message, undo);
    finishMission(what);
  });
  // 카톡이 온 휴대폰을 화면 위에 띄운다. Esc 로 닫아도 연 것으로 친다
  var phone = $('#talk-phone');
  room.on('demo:talk', function (e, talk, opened) {
    showTalk(phone, talk, opened);
    phone[0].showModal();
    phone.find('.push').trigger('focus');
  });
  room.on('demo:talk-closed', function () { phone[0].close(); });
  phone.on('cancel', function (e) {
    e.preventDefault();
    phone.find('.lock-screen').trigger('click');
  });
  $('.tab, [data-goto]').on('click', function (e) {
    e.preventDefault();
    var name = this.dataset.tab || this.dataset.goto;
    var list = this.dataset.list;
    smoothly(function () {
      showTab(name);
      if (list) showDemoList(room, list);
    });
  });
  $('#guide-go').on('click', goToMission);
  onReading(function (reading) { $('#demo-guide').toggleClass('tucked', reading); });
  $('#guide-close').on('click', function () { $('#demo-guide').prop('hidden', true); });
  renderGuide();
});
