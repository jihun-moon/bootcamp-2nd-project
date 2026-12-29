// 숙소: 그룹 취향(꼭 원하는 사람 수), 숙소 카드(점수·투표·조건), 말로 찾기·링크 올리기, 정한 숙소 근처. 다른 사람이 바꾸면(SSE stays) 다시 그린다
var tripId = $('body').data('trip-id');

// 설문 점수는 1~5. 1 은 "없어도 돼"(예전 답에만 있다), 5 는 "꼭 있어야 해"(survey.js)
var MAX_SCORE = 5;
var SPLIT_SCORE = 1; // 누가 이 점수를 줬으면 평균이 높아도 "의견 갈림"
var MUST_MIN_SCORE = 4;  // 가장 낮게 준 사람도 이 점수 이상이면 모두 꼭 원하는 조건
var PREVIEW_WAIT_MS = 700; // 손으로 치는 중에는 멈춘 뒤 한 번만 링크를 읽는다
var SVG_NS = 'http://www.w3.org/2000/svg';
var RADAR_CX = 180;
var RADAR_CY = 132;
var RADAR_RADIUS = 78;
var MIN_RADAR_AXES = 3;

var trip = null;
var board = null;
var previewedKey = null; // 마지막으로 읽은 링크와 이름. 같은 것을 두 번 읽지 않게
var previewHasPhoto = false; // 사진을 찾았으면 이름을 고쳐도 다시 읽지 않는다
var editingStayId = null; // 조건을 고치는 중인 내 숙소 id
var WISH_MAX = 100; // 서버 SearchRequest 와 같다
var STAYS_SHOWN = 6; // 후보 목록에 처음 보이는 수

// 그룹이 원하는 정도(평균)를 숙소가 가진 조건만큼 더한다
function groupScore(amenities) {
  return amenities.reduce(function (sum, key) {
    return sum + (board.preferences[key] ? board.preferences[key].avg : 0);
  }, 0);
}

// 설문한 사람 가운데 "꼭"이라고 한 사람의 몫(0~1)
function wantedShare(pref) {
  return pref.mustCount / board.surveyed;
}

// 바깥 사이트 사진은 https 주소만 그린다. http 는 https 화면에서 막히고, 그 밖의 꼴은 넣지 않는다
function isHttps(url) {
  return !!url && url.startsWith('https://');
}

function svgEl(tag, attrs) {
  var el = document.createElementNS(SVG_NS, tag);
  Object.keys(attrs || {}).forEach(function (key) { el.setAttribute(key, attrs[key]); });
  return el;
}

function radarAngle(i, count) {
  return -Math.PI / 2 + (2 * Math.PI * i) / count;
}

function radarPoint(i, count, val) {
  var dist = (val / MAX_SCORE) * RADAR_RADIUS;
  var angle = radarAngle(i, count);
  return [RADAR_CX + dist * Math.cos(angle), RADAR_CY + dist * Math.sin(angle)];
}

function radarPolygon(values) {
  return values.map(function (val, i) {
    var pt = radarPoint(i, values.length, val);
    return pt[0].toFixed(1) + ',' + pt[1].toFixed(1);
  }).join(' ');
}

function drawRadarGrid(svg, items) {
  for (var step = 1; step <= MAX_SCORE; step++) {
    var ring = items.map(function () { return step; });
    svg.appendChild(svgEl('polygon', {
      points: radarPolygon(ring), fill: 'none', stroke: 'var(--line)',
      'stroke-width': step === MAX_SCORE ? '1.5' : '1'
    }));
  }
  items.forEach(function (amenity, i) {
    var end = radarPoint(i, items.length, MAX_SCORE);
    svg.appendChild(svgEl('line', {
      x1: RADAR_CX, y1: RADAR_CY, x2: end[0].toFixed(1), y2: end[1].toFixed(1),
      stroke: 'var(--line)', 'stroke-width': '1'
    }));
    var labelPt = radarPoint(i, items.length, MAX_SCORE + 0.85);
    var cos = Math.cos(radarAngle(i, items.length));
    var anchor = 'middle';
    if (Math.abs(cos) >= 0.2) anchor = cos > 0 ? 'start' : 'end';
    // 의견이 갈린 조건은 빨갛고 굵게
    var split = board.preferences[amenity.key].min <= SPLIT_SCORE;
    var look = split ? { fill: 'var(--error)', weight: '600' } : { fill: 'var(--ink)', weight: '400' };
    var text = svgEl('text', {
      x: labelPt[0].toFixed(1), y: (labelPt[1] + 4).toFixed(1), 'text-anchor': anchor,
      fill: look.fill, 'font-size': '11.5', 'font-weight': look.weight
    });
    text.textContent = amenity.label;
    svg.appendChild(text);
  });
}

function drawRadarLayer(svg, values) {
  svg.appendChild(svgEl('polygon', {
    points: radarPolygon(values), fill: 'var(--accent)', 'fill-opacity': '0.22',
    stroke: 'var(--accent)', 'stroke-width': '2'
  }));
  values.forEach(function (val, i) {
    var pt = radarPoint(i, values.length, val);
    svg.appendChild(svgEl('circle', { cx: pt[0].toFixed(1), cy: pt[1].toFixed(1), r: '3.5', fill: 'var(--accent)' }));
  });
}

// 꼭 원하는 사람이 많은 쪽으로 불룩해지는 그림. 휴대폰에서는 막대와 겹쳐 길어지기만 해서 PC 에서만 보인다(style.css)
function renderRadar() {
  var svg = document.getElementById('pref-radar');
  if (!svg) return;
  while (svg.firstChild) svg.removeChild(svg.firstChild);
  var items = board.amenities.filter(function (amenity) { return board.preferences[amenity.key]; });
  var enough = board.surveyed > 0 && items.length >= MIN_RADAR_AXES;
  // SVG 는 hidden 프로퍼티가 없어 .prop 로는 안 숨는다(빈 칸 260px 이 남았다). 속성으로 단다
  svg.toggleAttribute('hidden', !enough);
  if (!enough) return;

  var values = items.map(function (item) { return wantedShare(board.preferences[item.key]) * MAX_SCORE; });
  drawRadarGrid(svg, items);
  drawRadarLayer(svg, values);
}

function renderPreferences() {
  var wanted = board.amenities.filter(function (amenity) {
    var pref = board.preferences[amenity.key];
    return pref && pref.mustCount > 0;
  });
  // 숙소를 정했으면 고르는 데 쓰던 것(취향, 찾기)은 치운다. "다시 투표하기"를 누르면 돌아온다
  var chosen = board.stays.some(function (stay) { return stay.chosen; });
  $('#stay-form').prop('hidden', chosen);
  $('#pref-box').prop('hidden', !board.surveyed || chosen);
  $('#pref-note').text(wanted.length ? '설문한 ' + board.surveyed + '명이 "꼭 있어야 해요"라고 고른 거예요.'
    : '아직 아무도 고르지 않았어요.');
  $('#pref-view').prop('hidden', !wanted.length);
  renderRadar();
  var list = $('#pref-bars').empty();
  // 아무도 안 고른 조건은 줄을 만들지 않는다. 일곱 줄이 늘 서 있으면 정작 원하는 것이 안 보인다
  wanted.forEach(function (amenity) {
    var pref = board.preferences[amenity.key];
    // 반은 꼭, 반은 싫다고 한 조건이 인기 조건처럼 보이지 않게 "의견 갈림"을 따로 보인다
    var split = pref.min <= SPLIT_SCORE;
    var bar = $('<div class="bar">').append($('<div class="fill">').css('width', wantedShare(pref) * 100 + '%'));
    $('<li class="pref-row">')
      .append($('<span>').text(amenity.label), bar,
        $('<span class="small">').toggleClass('warn-text', split).text(split ? '의견 갈림' : pref.mustCount + '명이 꼭'))
      .appendTo(list);
  });
}

function renderChosenBanner(chosenStay) {
  $('#chosen-banner').prop('hidden', !chosenStay);
  if (!chosenStay) return;
  $('#chosen-title').text(chosenStay.title);
  $('#btn-reopen').prop('hidden', !findMe(trip).host);
  renderStayWay(chosenStay);
  $('#stay-memo').prop('hidden', !chosenStay.memo).text(chosenStay.memo || '');
  $('#btn-memo').text(chosenStay.memo ? '메모 고치기' : '체크인 시간·비밀번호 적어 두기');
}

// 정한 숙소까지 카카오맵 길찾기. 지도에서 못 찾은 숙소면 숨긴다
function renderStayWay(chosenStay) {
  var spot = staySpots.find(function (found) { return found.id === chosenStay.id; });
  $('#stay-way').prop('hidden', !spot);
  if (!spot) return;
  $('#stay-minutes').text(spot.minutes ? carTime(spot.minutes) : '');
  $('#stay-way a').attr('href',
    'https://map.kakao.com/link/to/' + encodeURIComponent(spot.label) + ',' + spot.y + ',' + spot.x);
}

// PUT: /api/trips/1/stays/3/memo  { "memo": "체크인 3시, 문 비밀번호 1234*" }
function saveMemo(e) {
  e.preventDefault();
  var chosenStay = board.stays.find(function (stay) { return stay.chosen; });
  api('PUT', '/api/trips/' + tripId + '/stays/' + chosenStay.id + '/memo', { memo: $('#memo-text').val() })
    .done(function () {
      fold($('#memo-form'), $('#btn-memo'));
      showToast('적어 뒀어요. 떠나기 전날부터 개요 맨 위에도 떠요.');
      loadBoard();
    }).fail(function (xhr) {
      if (xhr.status !== 401) showToast('저장하지 못했어요. 다시 눌러 주세요.');
    });
}

function openMemo() {
  var form = $('#memo-form');
  if (!isFolded(form)) return fold(form, $('#btn-memo'));
  $('#memo-text').val($('#stay-memo').text());
  unfold(form, $('#btn-memo'));
  $('#memo-text').focus();
}

// 장 보러 갈 마트, 밥 먹을 곳, 기름 넣을 곳. 마트부터 지도와 같이 보이고, 누르면 바뀐다
var NEARBY_KINDS = [{ key: 'MART', label: '마트' }, { key: 'FOOD', label: '식당' }, { key: 'CAFE', label: '카페' },
  { key: 'STORE', label: '편의점' }, { key: 'GAS', label: '주유소' }];

function renderNearby(chosenStay) {
  $('#nearby').prop('hidden', !chosenStay);
  var box = $('#nearby-kinds');
  if (!chosenStay) box.empty();
  if (!chosenStay || box.children().length) return;
  NEARBY_KINDS.forEach(function (kind) {
    $('<button type="button" class="toggle">').attr('data-kind', kind.key).text(kind.label)
      .click(function () { pickNearby(kind.key); }).appendTo(box);
  });
  // 여행 중에 개요의 "근처 식당"을 누르고 왔으면 식당부터
  var fromTrip = location.hash === '#nearby';
  whenSeen($('#nearby')[0], function () { pickNearby(fromTrip ? 'FOOD' : 'MART'); });
  if (fromTrip) $('#nearby')[0].scrollIntoView();
}

function pickNearby(kind) {
  $('#nearby-kinds .toggle').each(function () { $(this).attr('aria-pressed', $(this).data('kind') === kind); });
  loadNearby(trip, kind);
}

// GET: /api/trips/1/stays/map  -> [{ "id": 3, "label": "숲속 독채 펜션", "x": 127.51, "y": 37.83, "minutes": 70 }]
// 후보가 어디쯤이고 우리 차로 얼마나 걸리는지. 길찾기를 기다리느라 늦게 오므로 카드를 먼저 그리고 채운다
var staySpots = [];
var spotsKey = null; // 어떤 후보들로 물었는지. 표만 바뀌었을 때는 다시 묻지 않는다
function loadStaySpots() {
  var key = JSON.stringify([board.surveyed, board.stays.map(function (stay) { return [stay.id, stay.title]; })]);
  if (!board.stays.length || key === spotsKey) return;
  spotsKey = key;
  api('GET', '/api/trips/' + tripId + '/stays/map').done(function (spots) {
    if (key !== spotsKey) return;
    staySpots = spots;
    renderStays();
  });
}

// 정한 뒤에는 근처 지도가 대신한다. 이름표를 누르면 그 숙소 카드로 간다
var drawnPins = null; // 지금 그려 둔 이름표들. 값이나 인원이 바뀌면 1인 값도 바뀌니 다시 그린다
function renderStayMap(closed) {
  var needless = closed || !board.stays.length || !staySpots.length;
  if (needless) $('#stay-map').prop('hidden', true);
  var pins = staySpots.map(stayPin);
  var pinsKey = JSON.stringify(pins);
  if (needless || pinsKey === drawnPins) return;
  drawnPins = pinsKey;
  loadKakaoMap().done(function () {
    var box = $('#stay-map').prop('hidden', false).empty();
    drawPlaces(box[0], pins, null);
  });
}

// 이름은 길어서 가까운 숙소끼리 겹친다. 고를 때 제일 먼저 보는 1인 값을 이름표로 쓰고, 값을 모르면 이름
function stayPin(spot) {
  var stay = board.stays.find(function (candidate) { return candidate.id === spot.id; });
  var label = stay && stay.price ? '1인 ' + manWon(pricePerPerson(stay)) : spot.label;
  return { label: label, title: spot.label, x: spot.x, y: spot.y, pick: function () { showStayCard(spot.id); } };
}

function showStayCard(stayId) {
  var go = function () {
    var card = $('#stay-' + stayId);
    if (card.prop('hidden')) $('#stay-list .fold-more button').click();
    card[0].scrollIntoView({ behavior: REDUCE_MOTION ? 'auto' : 'smooth', block: 'center' });
    delight(card);
  };
  if (!$('#stay-map').hasClass('big')) return go();
  // 크게 보던 지도를 먼저 닫는다. 닫힐 때 브라우저가 스크롤을 되돌린 다음에 옮긴다
  $(window).one('popstate', function () { setTimeout(go, 50); });
  history.back();
}

function minutesOf(stay) {
  var spot = staySpots.find(function (found) { return found.id === stay.id; });
  return spot ? spot.minutes : null;
}

// 후보를 하나씩 열어 견주지 않게 제일 가까운 곳과 제일 싼 곳을 짚어 준다.
// 몇 분, 몇천 원 차이로 "제일"이라고 하면 고르는 데 도움이 안 돼 그만큼 벌어졌을 때만
var NEAR_GAP = 5;
var CHEAP_GAP = 10000;
function isBest(stay, valueOf, gap) {
  var mine = valueOf(stay);
  if (!mine) return false;
  var others = board.stays.filter(function (other) { return other.id !== stay.id; }).map(valueOf).filter(Boolean);
  return others.length > 0 && others.every(function (value) { return value - mine >= gap; });
}

// 그룹 취향 점수가 높은 순(같으면 표 많은 순)으로 카드를 그린다. 결정된 숙소가 있으면 맨 위, 아니면 1등에 테를 칠한다
function renderStays() {
  var chosenStay = board.stays.find(function (stay) { return stay.chosen; });
  var closed = !!chosenStay;
  renderChosenBanner(chosenStay);
  renderNearby(chosenStay);
  loadStaySpots();
  renderStayMap(closed);

  var myVote = board.stays.find(function (stay) { return stay.voterIds.indexOf(trip.meId) >= 0; });
  var ranked = board.stays.slice().sort(function (a, b) {
    var chosenDiff = Number(b.chosen) - Number(a.chosen);
    return chosenDiff || groupScore(b.amenities) - groupScore(a.amenities)
      || b.voterIds.length - a.voterIds.length || a.id - b.id;
  });
  $('#stay-empty').prop('hidden', ranked.length > 0);
  // 숙소가 없을 때만 올리기가 이 화면의 할 일이다. 있으면 내 표(채움)가 할 일이라 테두리 단추로
  $('#btn-add').toggleClass('primary', !ranked.length);
  var myVotes = myVote ? 1 : 0;
  var countText = ranked.length ? ranked.length + '곳' + (closed ? '' : ' · 내 표 ' + myVotes + '/1') : '';
  $('#stay-count').text(countText);
  $('#btn-find').prop('hidden', closed || !ranked.length);
  renderNudge($('#vote-nudge'), trip, notVotedMembers(myVote, closed),
    { kind: 'VOTE', state: '숙소 표를 안 냈어요', ask: '숙소 하나만 골라 줘요', path: '/stays' });

  var list = $('#stay-list').empty();
  ranked.forEach(function (stay, i) { list.append(stayCard(stay, i, myVote, closed)); });
  // 후보가 많으면 앞의 여섯만. 사진 카드를 다 펴면 휴대폰에서 끝없이 내려야 한다
  // 이미 정했으면 정한 숙소 한 장만
  foldList(list, closed ? 1 : STAYS_SHOWN, '숙소', '곳');
}

// 표를 안 낸 사람(나 빼고). 후보가 둘 이상이고(하나면 고를 게 없다) 내가 표를 낸 뒤에만 찌른다. 마감됐으면 숨긴다
function notVotedMembers(myVote, closed) {
  if (closed || board.stays.length < 2 || !myVote) return [];
  var voted = new Set();
  board.stays.forEach(function (stay) {
    stay.voterIds.forEach(function (id) { voted.add(id); });
  });
  return appMembersOf(trip).filter(function (m) { return m.id !== trip.meId && !voted.has(m.id); });
}

function stayCard(stay, rank, myVote, closed) {
  var mine = myVote && myVote.id === stay.id;
  var highlight = stay.chosen || (!closed && rank === 0 && hasScore(stay));
  var card = $('<li class="box stay">').attr('id', 'stay-' + stay.id).toggleClass('best', highlight)
    .css('view-transition-name', 'stay-' + stay.id);
  if (isHttps(stay.imageUrl)) {
    card.append($('<img class="photo" alt="" loading="lazy" referrerpolicy="no-referrer">').attr('src', stay.imageUrl));
  }

  // 서버도 https 만 받지만, 링크로 다는 곳에서 한 번 더 본다(사진과 같게)
  var title = $('<span class="strong">').text(stay.title);
  if (isHttps(stay.url)) {
    title = $('<a target="_blank" rel="noopener noreferrer" class="strong">').attr('href', stay.url)
      .text(stay.title + ' ↗');
  }
  card.append($('<div class="between">').append(title, stayBadge(stay, rank)));

  if (stay.price) card.append(priceLine(stay));
  var minutes = minutesOf(stay);
  if (minutes && !closed) {   // 정한 뒤에는 맨 위 상자에 길찾기와 같이 있다
    var near = isBest(stay, minutesOf, NEAR_GAP) ? $('<span class="tag">').text('제일 가까워요') : null;
    card.append($('<p class="small">').text(carTime(minutes)).append(near));
  }
  card.append(editingStayId === stay.id ? amenityEditor(stay) : amenityChips(stay));
  var actions = cardActions(stay);
  if (actions) card.append(actions);

  var voters = stay.voterIds.map(function (id) { return memberName(trip, id); }).filter(Boolean);
  // 정한 뒤에는 누를 수 없는 투표 단추를 남기지 않는다. 누가 골랐는지만 보인다
  if (closed) return voters.length ? card.append($('<p class="muted small">').text(voters.join(', ') + ' 투표')) : card;
  card.append($('<div class="between">').append(
    $('<span class="muted small">').text(voters.length ? voters.join(', ') : '아직 표 없음'),
    $('<button type="button" class="btn">').toggleClass('primary', !!mine)
      .text(mine ? '내 표 ✓ ' + stay.voterIds.length : '투표 ' + stay.voterIds.length)
      .attr('aria-pressed', !!mine)
      .click(function () { vote(mine ? null : stay.id); })));
  return card;
}

// 지도에서 찾은 숙소는 바베큐·독채 같은 조건을 모른다. 모르는 곳에 "1위 · 취향 0.0점"을 붙이면 거짓 순위가 된다
function hasScore(stay) {
  return board.surveyed > 0 && stay.amenities.length > 0;
}

function stayBadge(stay, rank) {
  if (stay.chosen) {
    var chosenText = '여기로 정했어요';
    if (hasScore(stay)) chosenText += ' · 우리 취향 ' + (rank + 1) + '위';
    return $('<span class="rank">').text(chosenText);
  }
  if (!hasScore(stay)) return null;
  return $('<span class="rank">').text('우리 취향 ' + (rank + 1) + '위');
}

function cardActions(stay) {
  var isOwner = stay.addedById === trip.meId;
  var host = findMe(trip).host;
  if (!isOwner && !host) return null;

  // 올린 사람이 나간 숙소도 정리할 수 있게 방장도 고치고 지운다(둘 다 아니면 위에서 돌아갔다).
  // 고치기는 올린 사람 이름 옆에 둔다. "이 숙소로 결정" 옆에 있으면 결정을 고치는 것처럼 보인다
  var editing = editingStayId === stay.id;
  var addedBy = findMember(trip, stay.addedById);
  var addedText = isOwner ? '내가 올림' : addedBy ? addedBy.name + ' 님이 올림' : '나간 사람이 올림';
  var edit = editButton($('<button type="button">'), stay.title, editing && '닫기')
    .click(function () { editingStayId = editing ? null : stay.id; renderStays(); });
  var actions = $('<div class="between stay-actions">')
    .append($('<div class="row">').append($('<span class="muted small">').text(addedText), edit));
  if (host) {
    $('<button type="button" class="link small">').text(stay.chosen ? '결정 취소' : '이 숙소로 결정')
      .click(function () { chooseStay(stay.chosen ? null : stay.id); })
      .appendTo(actions);
  }
  return actions;
}

function amenityEditor(stay) {
  var box = $('<div class="toggle-grid two">');
  board.amenities.forEach(function (amenity) {
    var has = stay.amenities.indexOf(amenity.key) >= 0;
    $('<button type="button" class="toggle">').attr('aria-pressed', has).text(amenity.label)
      .click(function () { toggleAmenity(stay, amenity.key, !has); })
      .appendTo(box);
  });
  // 지우기는 카드마다 늘 보일 까닭이 없어 고치기를 열었을 때만 둔다
  var remove = $('<button type="button" class="link small error">').text('이 숙소 지우기')
    .click(function () { deleteStay(stay); });
  return $('<div class="stack">').append(box, $('<div>').append(remove));
}

// 숙소에 있는 조건. 모두 꼭 원하는 조건이 이 숙소에 없으면 "없음"으로 따로 짚어 준다
function amenityChips(stay) {
  var chips = $('<div class="row wrap">');
  board.amenities.forEach(function (amenity) {
    if (stay.amenities.indexOf(amenity.key) >= 0) chips.append($('<span class="chip on">').text(amenity.label));
  });
  missingMust(stay).forEach(function (a) { chips.append($('<span class="chip warn">').text(a.label + ' 없음')); });
  return chips;
}

function missingMust(stay) {
  return board.amenities.filter(function (amenity) {
    var pref = board.preferences[amenity.key];
    return pref && pref.min >= MUST_MIN_SCORE && stay.amenities.indexOf(amenity.key) < 0;
  });
}

// "1박 23.9만원" 크게, 아래 "2박 8명이면 1인 약 6만원". 예약 사이트에 다시 들어가 나눗셈하지 않게 우리 방 날짜·인원으로 바로 센다
function priceLine(stay) {
  var people = trip.members.length;
  var line = $('<p class="price">').text('1박 ' + manWon(stay.price) + ' ');
  if (!stay.chosen && isBest(stay, priceOf, CHEAP_GAP)) line.append($('<span class="tag">').text('제일 싸요'), ' ');
  if (people > 1) {
    var each = stayNights() + '박 ' + people + '명이면 1인 약 ' + manWon(pricePerPerson(stay));
    line.append($('<small>').text(each));
  }
  return line;
}

function priceOf(stay) {
  return stay.price;
}

function pricePerPerson(stay) {
  return stay.price * stayNights() / trip.members.length;
}

// 239000 -> "23.9만원"
function manWon(amount) {
  return (Math.round(amount / 1000) / 10).toLocaleString('ko-KR') + '만원';
}

// 방 날짜의 박 수. 날짜가 아직 없으면 1박으로 센다
function stayNights() {
  if (!trip.startDate || !trip.endDate) return 1;
  return Math.max(1, nightsBetween(trip.startDate, trip.endDate));
}

function renderForm() {
  var box = $('#stay-amenities');
  if (box.children().length) return; // 골라 둔 것이 다시 그릴 때 지워지지 않게 한 번만
  board.amenities.forEach(function (amenity) {
    $('<button type="button" class="toggle">').attr('data-key', amenity.key).attr('aria-pressed', false)
      .text(amenity.label)
      .click(function () { $(this).attr('aria-pressed', $(this).attr('aria-pressed') !== 'true'); })
      .appendTo(box);
  });
}

function pickedAmenities() {
  return $('#stay-amenities .toggle[aria-pressed="true"]').map(function () { return $(this).data('key'); }).get();
}

// POST: /api/trips/1/stays/preview  { "url": "https://..." 또는 앱 공유 글, "title": "브룩5" }
// -> { "title", "imageUrl", "price", "amenities": ["DETACHED"], "photoFromMap": false, "aiFilled": false }
// 링크를 붙여 넣으면 바로 읽어 이름·사진을 보이고, 소개 글에서 찾은 조건을 칠해 둔다. 사람이 이미 고친 칸은 건드리지 않는다.
// 이름 칸에 적힌 것도 같이 보낸다. 미리보기를 막는 사이트면 서버가 그 이름으로 카카오맵에서 사진을 찾는다
function previewLink() {
  var url = $('#stay-url').val().trim();
  var name = $('#stay-title').val().trim();
  var key = url + '\n' + name;
  if (!/https?:\/\/\S+\.\S+/.test(url) || key === previewedKey) return;
  previewedKey = key;
  previewHasPhoto = false;
  if (isFolded($('#stay-preview'))) unfold($('#stay-preview'));
  $('#preview-photo').prop('hidden', true);
  $('#preview-status').text('링크 읽는 중…');
  api('POST', '/api/trips/' + tripId + '/stays/preview', { url: url, title: name || null }).done(function (preview) {
    if ($('#stay-url').val().trim() !== url) return; // 읽는 사이 다른 링크로 바꿨으면 버린다
    previewHasPhoto = isHttps(preview.imageUrl);
    if (previewHasPhoto) $('#preview-photo').attr('src', preview.imageUrl).prop('hidden', false);
    if (preview.title && !$('#stay-title').val()) $('#stay-title').val(preview.title);
    if (preview.price && !$('#stay-price').val()) $('#stay-price').val(preview.price);
    preview.amenities.forEach(function (key) {
      $('#stay-amenities .toggle').filter(function () { return $(this).data('key') === key; })
        .attr('aria-pressed', true);
    });
    if (!$('#stay-title').val()) showDetails(true);
    $('#preview-status').text(previewMessage(preview));
  }).fail(function () {
    previewedKey = null;
    $('#preview-status').text('링크를 읽지 못했어요. 그래도 올릴 수 있어요.');
    showDetails(true);
  });
}

// 이름·가격·조건 칸을 편다. 펴면 단추는 할 일이 끝나 숨긴다
function showDetails(open) {
  var details = $('#stay-details');
  var button = $('#btn-stay-details');
  if (open === !isFolded(details)) return;
  if (open) unfold(details, button);
  else fold(details, button);
}

// 이름을 적거나 고치면, 링크가 사진을 못 준 경우에만 그 이름으로 다시 찾는다
function previewByName() {
  if (!previewHasPhoto) previewLink();
}

// 무엇을 어디서 찾았는지 그대로 말한다. 카카오맵 사진은 이름으로 찾은 것이라 따로 밝힌다
function previewMessage(preview) {
  if (!preview.title && !preview.imageUrl) {
    return '이 사이트는 링크로 정보를 안 보여 줘요. 아래에 숙소 이름을 적으면 사진을 찾아 올게요.';
  }
  var found = [];
  if (preview.title) found.push('이름');
  if (preview.imageUrl && !preview.photoFromMap) found.push('사진');
  if (preview.price) found.push('오늘 1박 ' + preview.price.toLocaleString('ko-KR') + '원');
  if (preview.amenities.length) found.push('조건 ' + preview.amenities.length + '개');
  var message = found.length ? '링크에서 찾아 채웠어요: ' + found.join(' · ') + '.' : '';
  if (preview.photoFromMap) message += ' 사진은 카카오맵에서 이름이 같은 숙소로 찾았어요.';
  else if (!preview.imageUrl) message += ' 사진은 못 찾았어요.';
  if (preview.price) message += ' 가격은 날짜마다 달라요.';
  if (preview.aiFilled) message += ' 1박 값·조건 일부는 AI가 소개 글을 읽고 채웠어요.';
  return (message + ' 틀린 곳은 "직접 적기"에서 고쳐요.').trim();
}

// GET: /api/trips/1/stays  -> { "amenities": [...], "preferences": {...}, "surveyed": 3, "stays": [...] }
function loadBoard() {
  return api('GET', '/api/trips/' + tripId + '/stays').done(renderBoard);
}

// 내가 표를 내거나 지웠을 때. 순위가 바뀌면 카드가 새 자리로 미끄러진다
function reloadSmoothly() {
  return api('GET', '/api/trips/' + tripId + '/stays').done(function (res) {
    smoothly(function () { renderBoard(res); });
  });
}

function renderBoard(res) {
  board = res;
  renderPreferences();
  renderStays();
  renderForm();
}

// PUT: /api/trips/1/votes/2  { "stayId": 3 }   같은 숙소를 다시 누르면 취소(null)
function vote(stayId) {
  api('PUT', '/api/trips/' + tripId + '/votes/' + trip.meId, { stayId: stayId })
    .fail(function (xhr) {
      if (xhr.status === 409) showToast('숙소가 정해져서 표를 바꿀 수 없어요.');
      else if (xhr.status !== 401) showToast('투표하지 못했어요. 다시 눌러 주세요.');
    })
    .always(function () {
      reloadSmoothly().done(function () { delight($('#stay-list .btn.primary')); });
    });
}

// PUT: /api/trips/1/stays/chosen  { "stayId": 3 }   방장만. null 이면 마감 풀기
function chooseStay(stayId) {
  // 표가 덜 모였는데 정하면 남은 사람은 표를 못 낸다. 실수로 누른 것이 아닌지 한 번 묻는다
  var voted = new Set();
  board.stays.forEach(function (stay) { stay.voterIds.forEach(function (id) { voted.add(id); }); });
  var notVoted = appMembersOf(trip).length - voted.size;
  if (stayId && notVoted > 0) {
    var ask = '아직 ' + notVoted + '명이 표를 안 냈어요. 지금 정하면 투표가 마감돼요. 정할까요?';
    askConfirm(ask, '이 숙소로 정하기').done(function () { saveChosenStay(stayId); });
    return;
  }
  saveChosenStay(stayId);
}

function saveChosenStay(stayId) {
  api('PUT', '/api/trips/' + tripId + '/stays/chosen', { stayId: stayId }).done(function () {
    var stay = board.stays.find(function (candidate) { return candidate.id === stayId; });
    if (!stay) {
      showToast('다시 투표할 수 있어요.');
      return;
    }
    var text = '[' + trip.title + '] 숙소 정했어요: ' + stay.title + (isHttps(stay.url) ? '\n' + stay.url : '')
      + '\n' + location.origin + '/trips/' + tripId + '/stays';
    offerNews(trip, 'STAY_SET', '숙소를 정했어요. 투표는 여기까지예요.', text);
  }).fail(function (xhr) {
    if (xhr.status !== 401) showToast('숙소는 방장만 정할 수 있어요.');
  }).always(reloadSmoothly);
}

// PATCH: /api/trips/1/stays/3  { "amenities": ["DETACHED", "HEATED_POOL"] }
function toggleAmenity(stay, key, checked) {
  var next = stay.amenities.filter(function (existing) { return existing !== key; });
  if (checked) next.push(key);
  api('PATCH', '/api/trips/' + tripId + '/stays/' + stay.id, { amenities: next })
    .fail(function (xhr) { if (xhr.status !== 401) showToast('조건을 고치지 못했어요. 다시 눌러 주세요.'); })
    .always(loadBoard);
}

// DELETE: /api/trips/1/stays/3
function deleteStay(stay) {
  askConfirm('"' + stay.title + '" 숙소를 지울까요? 받은 표도 같이 지워져요.', '지우기', true).done(function () {
    api('DELETE', '/api/trips/' + tripId + '/stays/' + stay.id).done(function () {
      if (editingStayId === stay.id) editingStayId = null;
      showToast('숙소를 지웠어요.');
    }).fail(function (xhr) {
      if (xhr.status !== 401) showToast('숙소를 지우지 못했어요. 다시 눌러 주세요.');
    }).always(reloadSmoothly);
  });
}

// 칸 하나로 두 가지를 받는다. 링크가 들어 있으면 올리기, 아니면 말로 찾기
function hasLink() {
  return /https?:\/\/\S+/.test($('#stay-url').val());
}

function paintForm() {
  var link = hasLink();
  $('#btn-add').text(link ? '올리기' : '찾기');
  $('#btn-stay-details').parent().prop('hidden', !link || !isFolded($('#stay-details')));
  if (link) $('#found').prop('hidden', true);
}

function submitForm(e) {
  e.preventDefault();
  if (hasLink()) addStay();
  else searchStays($('#stay-url').val().trim());
}

// POST: /api/trips/1/stays/search  { "wish": "바베큐 되는 조용한 독채" }
// -> { "words": ["독채펜션"], "places": [{ "name", "address", "url", "x", "y", "minutes": 70 }] }
var ALREADY_ADDED = '이미 올라와 있는 숙소예요. 목록에서 찾아보세요.';
var FOUND_FAILS = { 400: '숙소는 30곳까지 올릴 수 있어요.', 409: ALREADY_ADDED };
var ADD_FAILS = {
  400: '공유 글에서 링크를 못 찾았어요. 링크를 다시 붙여 주세요. (숙소는 30곳까지 올릴 수 있어요)',
  409: ALREADY_ADDED
};
var SEARCH_FAILS = {
  400: '방 지역이 비어 있어요. 방장이 지역을 넣으면 찾을 수 있어요.',
  429: '너무 자주 찾았어요. 잠시 뒤에 다시 해 주세요.',
  503: '지금은 지도에서 찾을 수 없어요. 링크를 붙여 주세요.'
};

function searchStays(wish) {
  if (!wish) {
    // 빈칸으로 "찾기"부터 누르는 사람이 많다. 아무 일도 안 일어나면 고장으로 보여서 펜션부터 찾아 준다
    wish = '펜션';
    $('#stay-url').val(wish);
  }
  $('#btn-add').text('찾는 중…');
  showFinding();
  api('POST', '/api/trips/' + tripId + '/stays/search', { wish: wish.slice(0, WISH_MAX) }).done(function (found) {
    $('#found-note').text(found.places.length
      ? found.words.join(' · ') + '로 찾았어요. 가격과 빈방, 바베큐 같은 조건은 이름을 눌러 확인해 주세요.'
      : '맞는 곳을 못 찾았어요. "독채", "풀빌라"처럼 짧게 적어 보세요.');
    showPlaces('#found', found.places, null, foundButton);
  }).fail(findFailed).always(findEnded);
}

function showFinding() {
  $('#btn-add, #btn-recommend').prop('disabled', true);
  $('#btn-other').prop('hidden', true);
  $('#found').prop('hidden', false);
  $('#found-note').text('지도에서 찾고 있어요. 몇 초 걸려요.');
  $('#found-map').prop('hidden', true).next('.map-open').remove();
  $('#found-list').html('<li class="skeleton"></li><li class="skeleton"></li><li class="skeleton"></li>');
}

function findFailed(xhr) {
  $('#found').prop('hidden', true);
  if (xhr.status !== 401) showToast(SEARCH_FAILS[xhr.status] || '숙소를 찾지 못했어요. 다시 눌러 주세요.');
}

function findEnded() {
  $('#btn-add, #btn-recommend').prop('disabled', false);
  paintForm();
}

// POST: /api/trips/1/stays/recommend  { "words": null, "seen": [] }
// -> { "words": ["독채펜션"], "picks": [{ "place": { "name", "url", ... }, "fits": ["독채"] }], "more": true }
// "다른 곳 보기"는 처음 받은 검색어와 이미 본 곳을 같이 보내 다음 세 곳을 받는다
var recommended = { words: null, seen: [] };

function recommendStays() {
  showFinding();
  api('POST', '/api/trips/' + tripId + '/stays/recommend', recommended).done(function (found) {
    var places = found.picks.map(function (pick) {
      var why = pick.fits.length ? '이름에 적힌 조건: ' + pick.fits.join(', ') : '';
      return $.extend({ why: why }, pick.place);
    });
    var none = recommended.seen.length ? '더 보여 드릴 곳이 없어요.' : '지금은 추천할 곳을 못 찾았어요.';
    recommended = {
      words: found.words,
      seen: recommended.seen.concat(places.map(function (place) { return place.url; }))
    };
    $('#found-note').text(places.length ? recommendNote(places) : none + ' 원하는 숙소를 말로 적거나 링크를 붙여 주세요.');
    $('#btn-other').prop('hidden', !found.more);
    showPlaces('#found', places, null, foundButton);
  }).fail(findFailed).always(findEnded);
}

// "꼭 원하는 조건(독채 4명, 온수풀 2명)에 맞춰 골랐어요."
function recommendNote(places) {
  var wanted = board.amenities.filter(function (amenity) {
    return board.preferences[amenity.key] && board.preferences[amenity.key].mustCount > 0;
  }).sort(function (a, b) {
    return board.preferences[b.key].mustCount - board.preferences[a.key].mustCount;
  }).slice(0, 3).map(function (amenity) {
    return amenity.label + ' ' + board.preferences[amenity.key].mustCount + '명';
  });
  var fits = places.some(function (place) { return place.why; });
  var how = '설문에 꼭 원하는 조건이 아직 없어서 가까운 곳부터 골랐어요.';
  if (wanted.length) {
    how = '꼭 원하는 조건(' + wanted.join(', ') + ')'
      + (fits ? '에 맞춰 골랐어요.' : '이 이름에 적힌 곳은 없어서 가까운 곳부터 골랐어요.');
  }
  return how + ' 가격과 빈방, 실제 시설은 이름을 눌러 확인해 주세요.';
}

// 이름·사진은 링크를 붙였을 때처럼 서버가 장소 소개에서 채운다
function foundButton(place) {
  var added = board.stays.some(function (stay) { return stay.url === place.url; });
  var button = $('<button type="button" class="btn small">').text(added ? '올렸어요' : '후보로').prop('disabled', added);
  return button.click(function () {
    button.prop('disabled', true).text('올리는 중…');
    api('POST', '/api/trips/' + tripId + '/stays', { url: place.url, title: place.name }).done(function () {
      button.text('올렸어요');
      showToast('후보에 올렸어요. 친구들 화면에도 바로 보여요.');
      loadBoard();
    }).fail(function (xhr) {
      button.prop('disabled', false).text('후보로');
      if (xhr.status !== 401) showToast(FOUND_FAILS[xhr.status] || '숙소를 올리지 못했어요. 다시 눌러 주세요.');
    });
  });
}

// POST: /api/trips/1/stays  { "url": "https://...", "title": "숲속 독채", "price": 240000, "amenities": ["DETACHED"] }
function addStay() {
  $('#btn-add').prop('disabled', true).text('올리는 중…');
  api('POST', '/api/trips/' + tripId + '/stays', {
    url: $('#stay-url').val().trim(),
    title: $('#stay-title').val().trim() || null,
    price: $('#stay-price').val() ? Number($('#stay-price').val()) : null,
    amenities: pickedAmenities()
  }).done(function () {
    $('#stay-form')[0].reset();
    $('#stay-amenities .toggle').attr('aria-pressed', false);
    fold($('#stay-preview'));
    showDetails(false);
    previewedKey = null;
    previewHasPhoto = false;
    showToast('숙소를 올렸어요. 친구들 화면에도 바로 보여요.');
    loadBoard();
  }).fail(function (xhr) {
    if (xhr.status !== 401) showToast(ADD_FAILS[xhr.status] || '숙소를 올리지 못했어요. 다시 눌러 주세요.');
  }).always(function () {
    $('#btn-add').prop('disabled', false);
    paintForm();
  });
}

$(function () {
  $('#stay-form').submit(submitForm);
  $('#btn-stay-details').click(function () { showDetails(true); });
  $('#btn-find').click(function () {
    $('#stay-form')[0].scrollIntoView({ behavior: REDUCE_MOTION ? 'auto' : 'smooth' });
    $('#stay-url')[0].focus({ preventScroll: true });
  });
  $('#btn-recommend').click(function () {
    recommended = { words: null, seen: [] };
    recommendStays();
  });
  $('#btn-other').click(recommendStays);
  $('#btn-reopen').click(function () { chooseStay(null); });
  $('#btn-memo').click(openMemo);
  $('#memo-form').submit(saveMemo);
  // 붙여 넣으면 바로, 손으로 치면 멈춘 뒤 읽는다
  var typing = null;
  $('#stay-url').on('paste', function () { setTimeout(function () { paintForm(); previewLink(); }, 0); })
    .on('input', function () { paintForm(); clearTimeout(typing); typing = setTimeout(previewLink, PREVIEW_WAIT_MS); });
  $('#stay-title').on('change', previewByName);

  loadTrip(tripId).done(function (res) {
    trip = res;
    // 후보가 하나도 없으면 이 화면의 할 일은 찾기라 맨 위로. 처음 열 때만 옮긴다(찾는 도중에 칸이 내려가지 않게)
    loadBoard().done(function () {
      if (!board.stays.length) $('#stay-form').prependTo('main');
    });
    // 설문을 끝낸 사람이 생기면 그룹 취향이 바뀐다
    listen(tripId, function (changed) {
      if (changed === 'members' || changed === 'trip' || changed === 'all') {
        loadTrip(tripId).done(function (t) { trip = t; loadBoard(); });
      } else if (changed === 'stays') {
        loadBoard();
      } else if (changed === 'cars') {
        refreshMarts(trip);
      }
    });
  });
});
