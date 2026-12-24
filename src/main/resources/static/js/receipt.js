// 우리 여행 영수증. 방·역할·숙소·교통비·장보기를 한 번에 읽어 영수증 한 장으로 그리고, 같은 내용을 그림(PNG)으로 만들어 보낸다
var tripId = $('body').data('trip-id');
var receiptLines = null; // 화면과 그림이 같이 쓰는 줄: { kind: 'title'|'meta'|'cut'|'row'|'total'|'note', left, right }

var WON_UNIT = 100; // 1인 몫은 100원 단위로 올려 보인다(서버 정산과 같다)

function nightsOf(trip) {
  if (!trip.startDate || !trip.endDate) return null;
  return Math.max(0, nightsBetween(trip.startDate, trip.endDate));
}

// 정한 숙소. 아직 안 정했으면 표를 가장 많이 받은 곳(같으면 먼저 올린 곳)
function pickStay(stays) {
  var chosen = stays.find(function (stay) { return stay.chosen; });
  if (chosen) return chosen;
  var ranked = stays.slice().sort(function (a, b) { return b.voterIds.length - a.voterIds.length || a.id - b.id; });
  return ranked[0] || null;
}

// parts: 역할 보드, 숙소 목록, 교통비(못 찾았으면 null), 장보기. 영수증 화면이 한 번에 읽어 넘긴다
function buildLines(trip, parts) {
  var people = trip.members.length;
  var meta = [trip.destination || '지역 미정', formatPeriod(trip.startDate, trip.endDate), people + '명'].join(' · ');
  var out = [];
  out.push({ kind: 'title', left: 'TripMate 여행 영수증' });
  out.push({ kind: 'meta', left: trip.title });
  out.push({ kind: 'meta', left: meta });
  out.push({ kind: 'cut' });
  addRoleLines(out, trip, parts.roleBoard);
  out.push({ kind: 'cut' });

  var stayPart = addStayLine(out, trip, parts.stays, parts.stayPaid);
  var total = stayPart + addTravelLines(out, trip, parts.travel) + addShoppingLine(out, parts.shopping);
  // 숙소값을 모른 채 "1인 예상 9,300원"만 찍으면 그 돈만 들고 온다
  var noStay = !stayPart && !isDayTrip(trip);
  if (total) out.push({ kind: 'total', left: noStay ? '숙소 빼고 1인' : '1인 예상', right: won(total) });
  else out.push({ kind: 'note', left: (isDayTrip(trip) ? '운전' : '숙소 가격과 운전') + '이 정해지면 1인 예상 금액이 찍혀요' });

  var rules = rulesText(trip.rules);
  if (rules) {
    out.push({ kind: 'cut' });
    out.push({ kind: 'note', left: '규칙 · ' + rules });
  }
  out.push({ kind: 'cut' });
  out.push({ kind: 'note', left: '단톡방 싸움 0회 · TripMate로 같이 정했어요' });
  // 그림이 단톡방·스토리로 퍼질 때 이 줄이 광고가 된다(그림 바닥 주소)
  out.push({ kind: 'note', left: '발행 ' + new Date().toLocaleDateString('ko-KR') + ' · 우리 여행도 정하기 → ' + location.host });
  return out;
}

// 역할: 칸마다 사람 이름과 첫 근거 하나
function addRoleLines(out, trip, roleBoard) {
  roleBoard.roles.forEach(function (role) {
    var picked = roleBoard.assignments.filter(function (a) { return a.roleId === role.id; });
    if (!picked.length) return;
    var names = picked.map(function (assignment) { return memberName(trip, assignment.memberId); }).join('·');
    var reason = (picked[0].reasons || [])[0];
    out.push({ kind: 'row', left: role.title + '  ' + names, right: reason || '' });
  });
  if (!roleBoard.assignments.length) out.push({ kind: 'note', left: '역할은 두 명이 설문하면 정해져요' });
}

// 숙소 줄을 더하고 1인 숙소비(1박 × 박 수 ÷ 인원)를 돌려준다. 날짜가 아직이면 1인 몫을 못 세니 아는 만큼(1박 가격)만 적고 0
// 가격을 안 적은 숙소면 정산에 적힌 숙소값(paid)으로 센다
function addStayLine(out, trip, stays, paid) {
  var stay = pickStay(stays);
  if (!stay) return 0;
  var nights = nightsOf(trip);
  var part = null;
  var right = '가격 미정';
  if (stay.price && nights !== null) {
    part = Math.ceil(stay.price * Math.max(1, nights) / trip.members.length / WON_UNIT) * WON_UNIT;
    right = won(part);
  } else if (stay.price) {
    right = '1박 ' + won(stay.price);
  } else if (paid) {
    part = Math.ceil(paid / trip.members.length / WON_UNIT) * WON_UNIT;
    right = won(part);
  }
  out.push({ kind: 'row', left: '숙소  ' + stay.title, right: right });
  return part || 0;
}

// 교통 줄을 더하고 내 1인 교통비를 돌려준다. 차를 나눴으면 내가 탄 차 값, 따로 가면 0. 안 나눴으면 모두 나눈 값
function addTravelLines(out, trip, travel) {
  var exemptRule = trip.rules.driverPaysFuel === false;
  var carLegs = travel ? travel.legs.filter(function (l) { return l.perRider !== null; }) : [];
  if (carLegs.length) {
    // 영수증은 단톡방에 그대로 올라가는 한 장이라 운전자 본인 몫(0원)이 아니라 차마다 "탄 사람 1인"을 줄로 적는다
    carLegs.forEach(function (leg) {
      var each = exemptRule && leg.perPassenger !== null ? leg.perPassenger : leg.perRider;
      var label = '교통  ' + leg.name + ' 차 ' + (leg.riderIds.length + 1) + '명' + (exemptRule ? ' · 운전자 빼고 나눔' : '');
      out.push({ kind: 'row', left: label, right: won(each) });
    });
    var myCar = carLegs.find(function (l) { return l.memberId === trip.meId || l.riderIds.indexOf(trip.meId) >= 0; });
    if (!myCar) return 0;
    if (!exemptRule || myCar.perPassenger === null) return myCar.perRider;
    // 운전자 빼기 규칙: 운전자 본인은 0, 탄 사람은 운전자 뺀 몫
    return myCar.memberId === trip.meId ? 0 : myCar.perPassenger;
  }
  if (!travel || travel.perPerson === null) return 0;
  var exempt = exemptRule && travel.perPassenger !== null;
  var move = exempt ? travel.perPassenger : travel.perPerson;
  out.push({ kind: 'row', left: '교통  기름값·통행료' + (exempt ? '(운전자 빼고)' : ''), right: won(move) });
  return move;
}

// 장보기 줄을 더하고 1인 몫을 돌려준다. 산 사람들이 적은 쓴 돈 합 ÷ 인원(서버가 100원 단위로 올림)
function addShoppingLine(out, shopping) {
  if (!shopping || !shopping.spent) return 0;
  var bought = shopping.items.concat(shopping.extras).filter(function (i) { return i.buyerId; }).length;
  out.push({ kind: 'row', left: '장보기  ' + bought + '가지', right: won(shopping.perPerson) });
  return shopping.perPerson;
}

function renderReceipt() {
  var box = $('#receipt').empty().removeClass('printing');
  receiptLines.forEach(function (line) {
    if (line.kind === 'cut') {
      box.append('<hr class="receipt-cut">');
      return;
    }
    var row = $('<p>').addClass('r-' + line.kind).append($('<span>').text(line.left));
    if (line.right) row.append($('<b>').text(line.right));
    box.append(row);
  });
  restartAnimation(box[0], 'printing'); // 다 그린 뒤 처음부터 뽑히게
}

// 그림(PNG) 크기와 줄 종류마다 높이·굵기·크기. 글꼴은 이미 받아 둔 Pretendard
var PNG_WIDTH = 720;
var PNG_PAD = 48;
var PNG_RIGHT_WIDTH = 220; // 오른쪽 칸(근거·금액) 폭
var LINE_HEIGHT = { title: 64, meta: 40, row: 52, total: 72, note: 40, cut: 36 };
var LINE_WEIGHT = { title: 800, meta: 400, row: 600, total: 800, note: 400 };
var LINE_SIZE = { title: 34, meta: 24, row: 26, total: 34, note: 22 };

function pngFont(weight, kind) {
  return weight + ' ' + LINE_SIZE[kind] + 'px ' + IMAGE_FONT;
}

// 그림(PNG): 화면의 영수증과 같은 줄을 canvas 에 그린다. 라이브러리 없이
function drawPng() {
  var ctx = document.createElement('canvas').getContext('2d');
  var drawn = wrapLines(ctx);
  // 아래 24px 는 톱니 자리
  var height = PNG_PAD * 2 + drawn.reduce(function (h, l) { return h + LINE_HEIGHT[l.kind]; }, 0) + 24;
  var canvas = ctx.canvas;
  canvas.width = PNG_WIDTH;
  canvas.height = height;
  ctx.fillStyle = '#ffffff';
  ctx.fillRect(0, 0, PNG_WIDTH, height);
  drawTeeth(ctx, height);
  var bottom = PNG_PAD;
  drawn.forEach(function (line) {
    bottom += LINE_HEIGHT[line.kind];
    drawLine(ctx, line, bottom - LINE_HEIGHT[line.kind] / 3);
  });
  return new Promise(function (resolve) { canvas.toBlob(resolve, 'image/png'); });
}

// 줄이 그림 폭을 넘으면 낱말 단위로 줄을 나눈다. 안 나누면 긴 줄이 옆으로 눌려 찍힌다.
// 오른쪽 칸(금액·이유)이 있는 줄은 왼쪽 글만 나누고 오른쪽 칸은 첫 줄에 둔다(긴 숙소 이름, 사람이 많은 역할)
function wrapLines(ctx) {
  var out = [];
  receiptLines.forEach(function (line) {
    if (line.kind === 'cut') {
      out.push(line);
      return;
    }
    var maxWidth = PNG_WIDTH - PNG_PAD * 2 - (line.right ? PNG_RIGHT_WIDTH : 0);
    ctx.font = pngFont(LINE_WEIGHT[line.kind], line.kind);
    if (ctx.measureText(line.left).width <= maxWidth) {
      out.push(line);
      return;
    }
    wrapWords(ctx, line.left, maxWidth).forEach(function (text, i) {
      out.push({ kind: line.kind, left: text, right: i === 0 ? line.right : undefined });
    });
  });
  return out;
}

// 영수증 아래 톱니(뜯은 자리)
function drawTeeth(ctx, height) {
  var size = 24;
  ctx.fillStyle = '#0f1214';
  for (var left = 0; left < PNG_WIDTH; left += size) {
    ctx.beginPath();
    ctx.moveTo(left, height);
    ctx.lineTo(left + size / 2, height - size / 2);
    ctx.lineTo(left + size, height);
    ctx.fill();
  }
}

// 제목·날짜·메모는 화면처럼 가운데, 줄(역할·금액)은 왼쪽. 오른쪽 칸이 있으면 오른쪽 끝에 맞춘다
function drawLine(ctx, line, base) {
  if (line.kind === 'cut') {
    ctx.strokeStyle = '#c4cad1';
    ctx.setLineDash([8, 8]);
    ctx.beginPath();
    ctx.moveTo(PNG_PAD, base);
    ctx.lineTo(PNG_WIDTH - PNG_PAD, base);
    ctx.stroke();
    ctx.setLineDash([]);
    return;
  }
  var center = line.kind === 'title' || line.kind === 'meta' || line.kind === 'note';
  var leftWidth = line.right ? PNG_WIDTH - PNG_PAD * 2 - PNG_RIGHT_WIDTH : PNG_WIDTH - PNG_PAD * 2;
  ctx.font = pngFont(LINE_WEIGHT[line.kind], line.kind);
  ctx.fillStyle = (line.kind === 'meta' || line.kind === 'note') ? IMAGE_COLORS.muted : IMAGE_COLORS.ink;
  ctx.textAlign = center ? 'center' : 'left';
  ctx.fillText(line.left, center ? PNG_WIDTH / 2 : PNG_PAD, base, leftWidth);
  if (!line.right) return;

  var total = line.kind === 'total';
  ctx.textAlign = 'right';
  ctx.fillStyle = total ? IMAGE_COLORS.accent : IMAGE_COLORS.ink;
  ctx.font = pngFont(total ? 800 : 500, line.kind);
  ctx.fillText(line.right, PNG_WIDTH - PNG_PAD, base, PNG_RIGHT_WIDTH);
}

// 휴대폰: 공유 창에 그림 파일째로(카톡 고르면 사진으로 간다). 그림 공유가 안 되는 곳(PC·카톡 안 브라우저)은 그림을 저장한다
function shareReceipt() {
  $('#btn-receipt-share').prop('disabled', true);
  if (!REDUCE_MOTION) {
    var receipt = document.getElementById('receipt');
    receipt.classList.remove('printing');
    restartAnimation(receipt, 'tear');
  }
  document.fonts.ready.then(drawPng).then(function (blob) {
    return shareImage(blob, 'tripmate-receipt.png', '우리 여행 영수증 나왔다 ㅋㅋ', '영수증 그림을 저장했어요. 단톡방에 올려 주세요.');
  }).catch(function () {
    showToast('영수증 그림을 못 만들었어요. 잠시 뒤 다시 눌러 주세요.');
  }).finally(function () { $('#btn-receipt-share').prop('disabled', false); });
}

// GET: /api/trips/1/roles, /api/trips/1/stays, /api/trips/1/roles/travel, /api/trips/1/shopping
// 교통비는 길찾기를 부르니 느리거나 안 될 수 있다. 실패해도 나머지로 영수증을 뽑는다
// settlement 는 정산 상자가 이미 읽는 중인 응답(settle.js initSettle)이라 한 번 더 부르지 않는다
function loadReceipt(trip, settlement) {
  var travel = $.Deferred();
  api('GET', '/api/trips/' + tripId + '/roles/travel')
    .done(function (data) { travel.resolve(data); })   // .done(travel.resolve) 는 (값, 상태, xhr) 셋을 넘겨 배열이 된다
    .fail(function () { travel.resolve(null); });
  // $.when 은 ajax 마다 [값, 상태, xhr] 를 넘겨서 [0] 으로 값을 꺼낸다
  $.when(api('GET', '/api/trips/' + tripId + '/roles'), api('GET', '/api/trips/' + tripId + '/stays'), travel,
    api('GET', '/api/trips/' + tripId + '/shopping'), settlement)
    .done(function (roles, stays, travelData, shopping, settled) {
      // message 가 오면 길을 못 찾은 것이라 교통 줄을 뺀다
      var usableTravel = (travelData && travelData.message) ? null : travelData;
      var stayPaid = settled[0].lines.filter(function (line) { return line.kind === 'STAY'; })
        .reduce(function (sum, line) { return sum + line.amount; }, 0);
      var parts = { roleBoard: roles[0], stays: stays[0].stays, travel: usableTravel, shopping: shopping[0],
        stayPaid: stayPaid };
      receiptLines = buildLines(trip, parts);
      renderReceipt();
      $('#btn-receipt-share').prop('disabled', false);
      // "영수증 뽑기"로 왔으면 정산 아래에 있는 영수증까지 내려 준다(휴대폰은 정산이 먼저다)
      if (location.hash === '#receipt') {
        $('.receipt-left')[0].scrollIntoView({ behavior: SCROLL_BEHAVIOR, block: 'start' });
      }
    })
    .fail(function () { $('#receipt .muted').text('영수증을 못 불러왔어요. 새로 고쳐 주세요.'); });
}

// 다음 방(2탄, 3탄)은 다녀온 뒤에 묻는다(떠나기 한 달 전에 "2탄 갈까요?"는 이르다). 다음 방이 이미 있으면 새로 열지 않고 그 방으로
function showNextTrip(trip) {
  var ended = trip.endDate && daysFromToday(trip.endDate) < 0;
  $('.again').prop('hidden', !ended && !trip.nextTripId);
  // 다녀온 뒤 이 화면의 할 일은 정산이라 맨 위 영수증 보내기는 테두리 단추로 낮춘다
  $('#btn-receipt-share').toggleClass('primary', !ended);
  var round = nextRound(trip.title);
  $('.again h2').text('이 멤버로 ' + round + ' 갈까요?');
  $('#btn-next-trip').text(round + ' 방 열기').off('click').click(function () { startNextTrip(trip, this); });
  if (!trip.nextTripId) return;
  $('.again h2').text(round + ' 방이 열려 있어요');
  $('#btn-next-trip').text(round + ' 방으로').off('click').click(function () {
    location.href = '/trips/' + trip.nextTripId;
  });
}

var PRINTING_LINES = ['영수증 종이 끼우는 중…', '총무가 계산기 두드리는 중…', '1원까지 맞춰 보는 중…', '잉크 채우는 중…'];

$(function () {
  $('#receipt .muted').text(PRINTING_LINES[Math.floor(Math.random() * PRINTING_LINES.length)]);
  $('#btn-receipt-share').text(shareLabel('카톡으로 영수증 보내기', '영수증 그림 저장하기')).click(shareReceipt);
  loadTrip(tripId).done(function (trip) {
    var settlement = initSettle(trip);
    showNextTrip(trip);
    loadReceipt(trip, settlement);
  });
});
