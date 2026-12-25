// 체험 방: 탭 바꾸기와, 하준이 되어 다섯 가지를 해 보는 아래 안내. 방 안의 단추는 demo-room.js
// 안내 차례. target 은 그 일을 하는 단추, did 는 demo-room.js 가 알려 주는 이름
var MISSIONS = [
  { did: 'vote', tab: 'stays', target: '[data-vote]', ask: '마음에 드는 숙소에 한 표 던져 보세요', go: '숙소 보기' },
  { did: 'claim', tab: 'shopping', target: '[data-claim]', ask: '고기든 술이든 하나만 맡아 보세요', go: '장보기 보기' },
  { did: 'poke', tab: 'overview', target: '[data-poke]', ask: '회비 안 낸 시우를 콕 찔러 보세요', go: '시우 찌르기' },
  { did: 'eve', tab: 'overview', target: '.ov-cars', ask: '출발 전날 저녁이에요. 카톡이 왔네요', go: '카톡 보기' },
  { did: 'received', tab: 'receipt', target: '[data-received]', ask: '다녀왔어요. 도윤이한테 돈 받았으면 눌러요', go: '정산 보기' }
];
var missionsDone = [];

function showTab(name) {
  $('.tab').each(function () {
    var on = this.dataset.tab === name;
    $(this).toggleClass('active', on).attr('aria-selected', on);
  });
  $('[data-panel]').each(function () { this.hidden = this.dataset.panel !== name; });
  window.scrollTo(0, 0);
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
  var room = $('.demo-room');
  bindDemoRoom(room);
  room.on('demo:did', function (e, what, message) {
    showToast(message);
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
    smoothly(function () { showTab(name); });
  });
  $('#guide-go').on('click', goToMission);
  onReading(function (reading) { $('#demo-guide').toggleClass('tucked', reading); });
  $('#guide-close').on('click', function () { $('#demo-guide').prop('hidden', true); });
  renderGuide();
});
