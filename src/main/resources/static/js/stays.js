// 숙소: 그룹 취향(꼭 원하는 사람 수), 숙소 카드(점수·투표·조건), 말로 찾기·링크 올리기, 정한 숙소 근처. 다른 사람이 바꾸면(SSE stays) 다시 그린다
var tripId = $('body').data('trip-id');

// 설문 점수는 1~5. 1 은 "없어도 돼"(예전 답에만 있다), 5 는 "없으면 아쉬워요"(survey.js)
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
var editingStayId = null; // 조건과 요금을 고치는 중인 숙소 id
var feeDraft = null; // 그 숙소에 적던 요금 { price, basePeople, extraPrice }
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

// 설문 마지막 장에서 물은 것. 독채는 "끌리는 숙소" 줄에 사람 수가 나와 여기서 뺀다
function askedAmenities() {
  return board.amenities.filter(function (amenity) {
    return amenity.key !== 'DETACHED' && board.preferences[amenity.key];
  });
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
  var items = askedAmenities();
  var enough = board.surveyed > 0 && items.length >= MIN_RADAR_AXES;
  // SVG 는 hidden 프로퍼티가 없어 .prop 로는 안 숨는다(빈 칸 260px 이 남았다). 속성으로 단다
  svg.toggleAttribute('hidden', !enough);
  if (!enough) return;

  var values = items.map(function (item) { return wantedShare(board.preferences[item.key]) * MAX_SCORE; });
  drawRadarGrid(svg, items);
  drawRadarLayer(svg, values);
}

function renderPreferences() {
  var wanted = askedAmenities().filter(function (amenity) { return board.preferences[amenity.key].mustCount > 0; });
  // 숙소를 정했으면 고르는 데 쓰던 것(취향, 찾기)은 치운다. "다시 투표하기"를 누르면 돌아온다
  var chosen = !!findChosen();
  $('#stay-form').prop('hidden', chosen);
  $('#pref-box').prop('hidden', !board.surveyed || chosen);
  // "끌리는 숙소 독채 5명 풀빌라 2명". 좁으면 종류째로 줄이 바뀐다
  $('#pref-types').empty().prop('hidden', !board.stayTypes.length)
    .append($('<span class="muted small">').text('끌리는 숙소'), board.stayTypes.map(function (type) {
      return $('<span class="strong">').text(type.label + ' ' + type.count + '명');
    }));
  $('#pref-note').text(wanted.length ? '설문한 ' + board.surveyed + '명이 없으면 아쉽다고 고른 거예요.'
    : '아직 아무도 고르지 않았어요.').prop('hidden', !wanted.length && board.stayTypes.length > 0);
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
        $('<span class="small">').toggleClass('warn-text', split).text(split ? '의견 갈림' : pref.mustCount + '명'))
      .appendTo(list);
  });
}

function renderChosenBanner(chosenStay) {
  $('#chosen-banner').prop('hidden', !chosenStay);
  if (!chosenStay) return;
  $('#chosen-title').text(chosenStay.title);
  $('#btn-reopen').prop('hidden', !findMe(trip).host).text(isSurveyNeeded(trip) ? '다시 투표하기' : '다시 고르기');
  renderStayWay(chosenStay);
  $('#stay-memo').prop('hidden', !chosenStay.memo).text(chosenStay.memo || '');
  $('#btn-memo').text(chosenStay.memo ? '메모 수정' : '체크인 시간·비밀번호 적어 두기');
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
  api('PUT', '/api/trips/' + tripId + '/stays/' + findChosen().id + '/memo', { memo: $('#memo-text').val() })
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
    glideTo(card);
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
  var chosen = findChosen();
  var closed = !!chosen;
  renderChosenBanner(chosen);
  renderNearby(chosen);
  loadStaySpots();
  renderStayMap(closed);

  var myVote = myVotedStay();
  var ranked = board.stays.slice().sort(function (a, b) {
    var chosenDiff = Number(b.chosen) - Number(a.chosen);
    return chosenDiff || groupScore(b.amenities) - groupScore(a.amenities)
      || b.voterIds.length - a.voterIds.length || a.id - b.id;
  });
  $('#stay-empty').prop('hidden', ranked.length > 0).text('아직 없어요. '
    + (isSurveyNeeded(trip) ? '후보를 추가하면 여기에서 다 같이 투표해요.' : '추가하면 1인 얼마인지까지 여기에서 견줘 봐요.'));
  // 숙소가 없을 때만 올리기가 이 화면의 할 일이다. 있으면 고르기가 할 일이라 테두리 단추로
  $('#btn-add').toggleClass('primary', !ranked.length);
  var voted = votedCount();
  var countText = ranked.length ? ranked.length + '곳' : '';
  if (voted && !closed && isSurveyNeeded(trip)) {
    countText += ' · ' + appMembersOf(trip).length + '명 중 ' + voted + '명 투표';
  }
  $('#stay-count').text(countText);
  $('#btn-find').prop('hidden', closed || !ranked.length);
  renderVoteLead(closed);
  renderNudge($('#vote-nudge'), trip, notVotedMembers(myVote, closed),
    { kind: 'VOTE', state: '숙소 표를 안 냈어요', ask: '숙소 하나만 골라 줘요', path: '/stays' });

  renderPriceBasis();
  var typing = $('.stay-fee input:focus').attr('name');
  var list = $('#stay-list').empty();
  ranked.forEach(function (stay, i) { list.append(stayCard(stay, i, myVote, closed)); });
  // 후보가 많으면 앞의 여섯만. 사진 카드를 다 펴면 휴대폰에서 끝없이 내려야 한다
  // 이미 정했으면 정한 숙소 한 장만
  foldList(list, closed ? 1 : STAYS_SHOWN, '숙소', '곳');
  if (typing) $('.stay-fee input[name="' + typing + '"]').focus();
}

function findChosen() {
  return board.stays.find(function (stay) { return stay.chosen; });
}

function myVotedStay() {
  return board.stays.find(function (stay) { return stay.voterIds.indexOf(trip.meId) >= 0; });
}

// 혼자거나 둘이 가는 방의 방장은 투표 없이 바로 정한다
function isVoter() {
  return isSurveyNeeded(trip) || !findMe(trip).host;
}

function votedCount() {
  return board.stays.reduce(function (sum, stay) { return sum + stay.voterIds.length; }, 0);
}

// 표를 제일 많이 받은 곳. 같은 표면 여럿이고, 아직 표가 없으면 빈 목록
function leadingStays() {
  var most = Math.max.apply(null, board.stays.map(function (stay) { return stay.voterIds.length; }));
  return board.stays.filter(function (stay) { return most > 0 && stay.voterIds.length === most; });
}

// "지금 1등 사천진 오션뷰 독채 4표". 카드를 다 내려 보지 않아도 어디로 기우는지 안다
function renderVoteLead(closed) {
  var leaders = leadingStays();
  var text = '마음에 드는 곳에 한 표씩 눌러 주세요.';
  if (leaders.length) {
    var titles = leaders.map(function (stay) { return stay.title; }).join(', ');
    if (leaders.length > 2) titles = leaders.length + '곳이 똑같이';
    text = '지금 1등 ' + titles + ' ' + leaders[0].voterIds.length + '표' + (leaders.length > 1 ? '씩' : '');
  }
  $('#vote-lead').text(text).prop('hidden', closed || !board.stays.length || !isSurveyNeeded(trip));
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
      .text(stay.title + PAGE_ARROW);
  }
  card.append(stayBadge(stay, rank), $('<div class="between">').append(title, stayEditButton(stay)));

  if (stay.price) card.append(priceLine(stay));
  else if (canEdit(stay) && editingStayId !== stay.id) card.append(priceAsk(stay));
  var minutes = minutesOf(stay);
  if (minutes && !closed) {   // 정한 뒤에는 맨 위 상자에 길찾기와 같이 있다
    var near = isBest(stay, minutesOf, NEAR_GAP) ? $('<span class="tag">').text('제일 가까워요') : null;
    card.append($('<p class="small">').text(carTime(minutes)).append(near));
  }
  card.append(editingStayId === stay.id ? stayEditor(stay) : amenityChips(stay));
  card.append(voteRow(stay, !!mine, closed));
  if (!closed && canDecide(stay)) {
    // 모두 표를 냈고 1등이 하나면 이제 정하기만 남았다. 덜 모였거나 같은 표면 아직 채우지 않는다
    var settled = leadingStays().length === 1 && votedCount() === appMembersOf(trip).length;
    card.append(decideButton(stay).addClass('btn block').toggleClass('primary', settled));
  }
  return card;
}

// 방장이 표를 냈으면 1등 카드에 정하는 단추가 뜬다. 다른 곳으로 정하는 단추는 "수정" 안에 있다
function canDecide(stay) {
  return isVoter() && findMe(trip).host && !!myVotedStay() && leadingStays().indexOf(stay) >= 0;
}

// 카드 맨 아래 한 줄: 누가 골랐는지와 내가 누를 단추 하나
function voteRow(stay, mine, closed) {
  var names = stay.voterIds.map(function (id) { return memberName(trip, id); }).filter(Boolean).join(', ');
  // 정한 뒤에는 누를 수 없는 투표 단추를 남기지 않는다. 누가 골랐는지만 보인다
  if (closed) return names ? $('<p class="muted small">').text(names + ' 투표') : null;
  var text = names ? stay.voterIds.length + '표 · ' + names : '아직 표 없음';
  if (!isVoter()) text = names ? names + ' 님이 골랐어요' : '';
  var button = decideButton(stay).addClass('btn');
  if (isVoter()) {
    button = $('<button type="button" class="btn vote">').text(mine ? '내 표 ✓' : '투표하기').attr('aria-pressed', mine)
      .click(function () { vote(mine ? null : stay.id); });
  }
  return $('<div class="between">').append($('<span class="muted small">').text(text), button);
}

function decideButton(stay) {
  return $('<button type="button">').text('이 숙소로 정하기').click(function () { chooseStay(stay); });
}

// 지도에서 찾은 숙소는 바베큐·독채 같은 조건을 모른다. 모르는 곳에 "1위 · 취향 0.0점"을 붙이면 거짓 순위가 된다
function hasScore(stay) {
  return board.surveyed > 0 && stay.amenities.length > 0;
}

function stayBadge(stay, rank) {
  if (stay.chosen) {
    var chosenText = '여기로 정했어요';
    if (hasScore(stay)) chosenText += ' · 우리 취향 ' + (rank + 1) + '위';
    return $('<p class="rank">').text(chosenText);
  }
  if (!hasScore(stay)) return null;
  return $('<p class="rank">').text('우리 취향 ' + (rank + 1) + '위');
}

function canEdit(stay) {
  return stay.addedById === trip.meId || findMe(trip).host;
}

// stay 가 null 이면 닫는다
function openEditor(stay) {
  editingStayId = stay && stay.id;
  feeDraft = stay && { price: stay.price, basePeople: stay.basePeople, extraPrice: stay.extraPrice };
  smoothly(renderStays);
}

// 올린 사람이 나간 숙소도 정리할 수 있게 방장도 고치고 지운다. 자리는 다른 상자처럼 제목 오른쪽 끝
function stayEditButton(stay) {
  if (!canEdit(stay)) return null;
  var editing = editingStayId === stay.id;
  return editButton($('<button type="button">'), stay.title, editing && '닫기')
    .click(function () { openEditor(editing ? null : stay); });
}

// "하은 님이 올림". 카드마다 늘 보일 까닭이 없어 수정을 열었을 때만 둔다
function addedText(stay) {
  if (stay.addedById === trip.meId) return '내가 올림';
  var addedBy = findMember(trip, stay.addedById);
  return addedBy ? addedBy.name + ' 님이 올림' : '나간 사람이 올림';
}

// 요금 세 칸과 있는 것. 있는 것은 누르면 바로, 요금은 세 칸을 다 적고 한 번에 저장한다
function stayEditor(stay) {
  var box = $('<div class="toggle-grid two">');
  board.amenities.forEach(function (amenity) {
    var has = stay.amenities.indexOf(amenity.key) >= 0;
    $('<button type="button" class="toggle">').attr('aria-pressed', has).text(amenity.label)
      .click(function () { toggleAmenity(stay, amenity.key, !has); })
      .appendTo(box);
  });
  var boxNote = $('<p class="muted small">').text('이 숙소에 있는 것을 눌러 주세요. 누르면 바로 저장돼요.');
  var rare = $('<div class="between">').append($('<button type="button" class="link small error">').text('이 숙소 삭제')
    .click(function () { deleteStay(stay); }));
  // 정한 숙소는 맨 위 상자의 "다시 투표하기"로 푼다
  var alreadyShown = stay.chosen || !isVoter() || canDecide(stay);
  if (findMe(trip).host && !alreadyShown) rare.prepend(decideButton(stay).addClass('link small'));
  var added = $('<p class="muted small">').text(addedText(stay));
  return $('<div class="stack">').append(added, feeForm(stay), boxNote, box, rare);
}

// 적던 값은 feeDraft 에 둔다. 친구가 표를 내면 카드를 새로 그려서 칸에만 두면 지워진다
function feeForm(stay) {
  var field = function (key, label, length) {
    var input = $('<input type="text" inputmode="numeric" autocomplete="off" class="money">')
      .attr({ name: key, maxlength: length }).val(commaNumber(feeDraft[key]))
      .on('input', function () { feeDraft[key] = numberIn(this); });
    return $('<label>').text(label).append(input);
  };
  return $('<form class="stack tight stay-fee">').append(
    field('price', '1박 가격 (원)', 11),
    $('<div class="pair">').append(
      field('basePeople', '기준 인원 (명)', 2), field('extraPrice', '1명 추가 (1박, 원)', 9)),
    $('<button type="submit" class="btn">').text('저장')
  ).submit(function (e) {
    e.preventDefault();
    saveFee(stay);
  });
}

// PATCH: /api/trips/1/stays/3  { "fee": { "price": 240000, "basePeople": 4, "extraPrice": 20000 } }
function saveFee(stay) {
  api('PATCH', '/api/trips/' + tripId + '/stays/' + stay.id, { fee: feeDraft }).done(function () {
    editingStayId = null;
    showToast('요금을 저장했어요.');
    loadBoard();
  }).fail(function (xhr) {
    if (xhr.status !== 401) showToast('요금을 저장하지 못했어요. 숫자를 확인해 주세요.');
  });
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

// "1박 32만원" 크게, 아래 "2박 64만원 · 1인 약 8만원". 예약 사이트에 다시 들어가 셈하지 않게 우리 방 날짜·인원으로 바로 센다
function priceLine(stay) {
  var people = trip.members.length;
  var line = $('<p class="price">').text('1박 ' + manWon(nightPrice(stay)) + ' ');
  if (!stay.chosen && isBest(stay, nightPrice, CHEAP_GAP)) line.append($('<span class="tag">').text('제일 싸요'), ' ');
  var nights = stayNights();
  var sums = [];
  if (nights > 1) sums.push(nights + '박 ' + manWon(nightPrice(stay) * nights));
  if (people > 1) sums.push('1인 약 ' + manWon(pricePerPerson(stay)));
  if (sums.length) line.append($('<small>').text(sums.join(' · ')));
  var extra = extraPeople(stay, people);
  if (extra) {
    line.append($('<small>').text('기준 ' + stay.basePeople + '명에 ' + extra + '명 추가 요금까지 더했어요'));
  }
  return line;
}

// 추천에서 올린 숙소는 값이 비어 있다. 값을 알아야 1인 얼마인지 나오니 고칠 수 있는 사람에게만 적는 단추를 보인다
function priceAsk(stay) {
  var button = $('<button type="button" class="link small">').text('1박 가격 적기')
    .click(function () { openEditor(stay); });
  return $('<p>').append(button);
}

function nightPrice(stay) {
  return stay.price ? stayNightPrice(stay, trip.members.length) : null;
}

function pricePerPerson(stay) {
  return nightPrice(stay) * stayNights() / trip.members.length;
}

// 카드마다 "2박 8명이면"을 되풀이하지 않게 무엇으로 셈했는지는 목록 위에 한 번만
function renderPriceBasis() {
  var hasPrice = board.stays.some(function (stay) { return stay.price; });
  var people = trip.members.length;
  var days = trip.startDate ? stayNights() + '박' : '날짜가 아직 없어 1박';
  // 혼자면 나눌 사람이 없어 카드의 "2박 96만원"이 다 말한다
  $('#price-basis').prop('hidden', !hasPrice || people < 2 && !!trip.startDate)
    .text(days + (people < 2 ? '' : ' · ' + people + '명') + '으로 셈했어요');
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
    if (preview.price && !$('#stay-price').val()) $('#stay-price').val(commaNumber(preview.price));
    preview.amenities.forEach(function (key) {
      $('#stay-amenities .toggle').filter(function () { return $(this).data('key') === key; })
        .attr('aria-pressed', true);
    });
    if (!$('#stay-title').val()) showDetails(true);
    $('#preview-status').text(previewMessage(preview));
  }).fail(function (xhr) {
    previewedKey = null;
    $('#preview-status').text(xhr.status === 429 ? TOO_OFTEN : '링크를 읽지 못했어요. 그래도 올릴 수 있어요.');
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
    smoothly(function () {
      var wasOpen = !findChosen();
      renderBoard(res);
      // 방금 정했으면 카드가 한 장으로 줄어든다. 고치던 칸 한가운데가 아니라 정한 숙소가 보이게
      if (wasOpen && findChosen()) showFirst($('#chosen-banner'));
    });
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
  var before = myVotedStay();
  api('PUT', '/api/trips/' + tripId + '/votes/' + trip.meId, { stayId: stayId })
    .done(function () {
      if (!stayId && before) showToast('내 표를 뺐어요.', function () { vote(before.id); });
    })
    .fail(function (xhr) {
      if (xhr.status === 409) showToast('숙소가 정해져서 표를 바꿀 수 없어요.');
      else if (xhr.status !== 401) showToast('투표하지 못했어요. 다시 눌러 주세요.');
    })
    .always(function () {
      reloadSmoothly().done(function () { delight($('#stay-list .vote[aria-pressed="true"]')); });
    });
}

// 정하면 투표가 마감되고 친구에게 알림이 간다. 실수로 누른 것이 아닌지 한 번 묻는다(혼자면 바로)
function chooseStay(stay) {
  var people = appMembersOf(trip).length;
  if (people < 2) return saveChosenStay(stay.id);
  var ask = '"' + stay.title + '", 이곳으로 정할까요? ';
  var notVoted = people - votedCount();
  if (!isSurveyNeeded(trip)) ask += '친구에게 바로 알려요.';
  else if (notVoted > 0) ask += '아직 ' + notVoted + '명이 표를 안 냈어요. 정하면 투표가 마감되고 모두에게 알려요.';
  else ask += '투표가 마감되고 모두에게 알려요.';
  askConfirm(ask, '이 숙소로 정하기').done(function () { saveChosenStay(stay.id); });
}

function reopenVote() {
  if (!isSurveyNeeded(trip)) return saveChosenStay(null);
  askConfirm('정한 숙소를 풀고 다시 투표할까요? 낸 표는 그대로 있어요.', '다시 투표하기')
    .done(function () { saveChosenStay(null); });
}

// PUT: /api/trips/1/stays/chosen  { "stayId": 3 }   방장만. null 이면 마감 풀기
function saveChosenStay(stayId) {
  var voting = isSurveyNeeded(trip);
  api('PUT', '/api/trips/' + tripId + '/stays/chosen', { stayId: stayId }).done(function () {
    var stay = board.stays.find(function (candidate) { return candidate.id === stayId; });
    editingStayId = null;
    if (!stay) {
      showToast(voting ? '다시 투표할 수 있어요.' : '다시 고를 수 있어요.');
      return;
    }
    var text = '[' + trip.title + '] 숙소 정했어요: ' + stay.title + (isHttps(stay.url) ? '\n' + stay.url : '')
      + '\n' + location.origin + '/trips/' + tripId + '/stays';
    tellNews(trip, 'STAY_SET', '숙소를 정했어요.' + (voting ? ' 투표는 여기까지예요.' : ''), text);
  }).fail(function (xhr) {
    if (xhr.status !== 401) showToast('숙소는 방장만 정할 수 있어요.');
  }).always(reloadSmoothly);
}

// PATCH: /api/trips/1/stays/3  { "amenities": ["DETACHED", "HEATED_POOL"] }
function toggleAmenity(stay, key, checked) {
  var next = stay.amenities.filter(function (existing) { return existing !== key; });
  if (checked) next.push(key);
  api('PATCH', '/api/trips/' + tripId + '/stays/' + stay.id, { amenities: next })
    .fail(function (xhr) { if (xhr.status !== 401) showToast('조건을 수정하지 못했어요. 다시 눌러 주세요.'); })
    .always(loadBoard);
}

// DELETE: /api/trips/1/stays/3
function deleteStay(stay) {
  askConfirm('"' + stay.title + '" 숙소를 삭제할까요? 받은 표도 같이 지워져요.', '삭제', true).done(function () {
    api('DELETE', '/api/trips/' + tripId + '/stays/' + stay.id).done(function () {
      if (editingStayId === stay.id) editingStayId = null;
      showToast('숙소를 삭제했어요.');
    }).fail(function (xhr) {
      if (xhr.status !== 401) showToast('숙소를 삭제하지 못했어요. 다시 눌러 주세요.');
    }).always(reloadSmoothly);
  });
}

// 칸 하나로 두 가지를 받는다. 링크가 들어 있으면 추가, 아니면 말로 찾기
function hasLink() {
  return /https?:\/\/\S+/.test($('#stay-url').val());
}

function paintForm() {
  var link = hasLink();
  var empty = !$('#stay-url').val().trim();
  $('#btn-add').text(empty ? '우리에게 맞는 곳 추천받기' : '찾기');
  if (link) $('#btn-add').text('추가');
  $('#btn-stay-details').parent().prop('hidden', !link || !isFolded($('#stay-details')));
  if (link) $('#found').prop('hidden', true);
}

function submitForm(e) {
  e.preventDefault();
  var wish = $('#stay-url').val().trim();
  if (hasLink()) return addStay();
  if (wish) return searchStays(wish);
  pickType(null);
}

function pickType(type) {
  pickedType = type;
  seenPlaces = [];
  recommendStays();
}

// POST: /api/trips/1/stays/search  { "wish": "바베큐 되는 조용한 독채" }
// -> { "words": ["독채펜션"], "places": [{ "name", "address", "url", "x", "y", "minutes": 70 }] }
var ALREADY_ADDED = '이미 올라와 있는 숙소예요. 목록에서 찾아보세요.';
var TOO_OFTEN = '너무 자주 찾았어요. 잠시 뒤에 다시 해 주세요.';
var FOUND_FAILS = { 400: '숙소는 30곳까지 추가할 수 있어요.', 409: ALREADY_ADDED, 429: TOO_OFTEN };
var ADD_FAILS = {
  400: '공유 글에서 링크를 못 찾았어요. 링크를 다시 붙여 주세요. (숙소는 30곳까지 추가할 수 있어요)',
  409: ALREADY_ADDED,
  429: TOO_OFTEN
};
var SEARCH_FAILS = {
  400: '방 지역이 비어 있어요. 방장이 지역을 넣으면 찾을 수 있어요.',
  429: TOO_OFTEN,
  503: '지금은 지도에서 찾을 수 없어요. 링크를 붙여 주세요.'
};

function searchStays(wish) {
  showFinding();
  api('POST', '/api/trips/' + tripId + '/stays/search', { wish: wish.slice(0, WISH_MAX) }).done(function (found) {
    $('#found-note').text(found.places.length
      ? found.words.join(' · ') + ' 검색 결과예요. 가격과 빈방, 바베큐 같은 조건은 이름을 눌러 확인해 주세요.'
      : '맞는 곳을 못 찾았어요. "독채", "풀빌라"처럼 짧게 적어 보세요.');
    showPlaces('#found', found.places, null, foundButton);
  }).fail(findFailed).always(findEnded);
}

function showFinding() {
  $('#btn-add').prop('disabled', true).text('찾는 중…');
  $('#btn-other').prop('hidden', true);
  $('#found').prop('hidden', false);
  $('#found-types').prop('hidden', true);
  $('#found-note').text('지도에서 찾고 있어요. 몇 초 걸려요.');
  $('#found-map').prop('hidden', true).next('.map-open').remove();
  $('#found-list').html('<li class="skeleton"></li><li class="skeleton"></li><li class="skeleton"></li>');
}

function findFailed(xhr) {
  $('#found').prop('hidden', true);
  if (xhr.status !== 401) showToast(SEARCH_FAILS[xhr.status] || '숙소를 찾지 못했어요. 다시 눌러 주세요.');
}

function findEnded() {
  $('#found-types .chip').prop('disabled', false);
  $('#btn-add').prop('disabled', false);
  paintForm();
}

// POST: /api/trips/1/stays/recommend  { "type": null, "seen": [] }
// -> { "picks": [{ "place": { "name", "url", ... }, "type": "독채", "likes": 5 }], "more": true }
var pickedType = null; // 결과 위 칩에서 고른 종류. null 이면 설문대로
var seenPlaces = []; // "다른 곳 보기"를 누르면 이미 본 곳을 같이 보내 다음 세 곳을 받는다

function recommendStays() {
  showFinding();
  renderTypeChips();
  var body = { type: pickedType, seen: seenPlaces };
  api('POST', '/api/trips/' + tripId + '/stays/recommend', body).done(function (found) {
    var places = found.picks.map(function (pick) {
      var why = pick.type ? '끌리는 숙소 ' + pick.type + ' ' + pick.likes + '명' : '';
      return $.extend({ why: why }, pick.place);
    });
    var none = seenPlaces.length ? '더 보여 드릴 곳이 없어요.' : '지금은 추천할 곳을 못 찾았어요.';
    seenPlaces = seenPlaces.concat(places.map(function (place) { return place.url; }));
    $('#found-note').text(places.length ? recommendNote() : none + ' 원하는 숙소를 말로 적거나 링크를 붙여 주세요.');
    $('#btn-other').prop('hidden', !found.more);
    showPlaces('#found', places, null, foundButton);
  }).fail(findFailed).always(findEnded);
}

// 가격이나 시설로는 지도에서 못 거른다. 지도가 잘 찾는 숙소 종류로만 거른다
function renderTypeChips() {
  $('#found-types').prop('hidden', false).find('.chip').each(function () {
    $(this).attr('aria-pressed', ($(this).data('type') || null) === pickedType).prop('disabled', true);
  });
  $('#type-all').text(board.stayTypes.length ? '설문대로' : '펜션');
}

function recommendNote() {
  if (pickedType) return '가격과 빈방, 실제 시설은 이름을 눌러 확인해 주세요.';
  var checkFirst = ' 가격과 빈방, 실제 시설은 이름을 눌러 확인해 주세요.';
  if (!isSurveyNeeded(trip) && !board.stayTypes.length) return '가까운 펜션으로 찾았어요. 다른 종류는 위에서 골라요.' + checkFirst;
  var how = board.stayTypes.length ? '설문에서 끌린다고 한 숙소를 종류마다 돌아가며 골랐어요.'
    : '설문에서 끌리는 숙소를 고른 사람이 아직 없어서 펜션으로 찾았어요.';
  return how + checkFirst;
}

// 이름·사진은 링크를 붙였을 때처럼 서버가 장소 소개에서 채운다
function foundButton(place) {
  var added = board.stays.some(function (stay) { return stay.url === place.url; });
  var button = $('<button type="button" class="btn small">').text(added ? '추가했어요' : '추가').prop('disabled', added);
  return button.click(function () {
    button.prop('disabled', true).text('추가하는 중…');
    api('POST', '/api/trips/' + tripId + '/stays', { url: place.url, title: place.name }).done(function () {
      button.text('추가했어요');
      showToast('후보에 추가했어요. 친구들 화면에도 바로 보여요.');
      loadBoard();
    }).fail(function (xhr) {
      button.prop('disabled', false).text('추가');
      if (xhr.status !== 401) showToast(FOUND_FAILS[xhr.status] || '숙소를 추가하지 못했어요. 다시 눌러 주세요.');
    });
  });
}

// POST: /api/trips/1/stays  { "url": "https://...", "title": "숲속 독채", "price": 240000, "amenities": ["DETACHED"] }
function addStay() {
  $('#btn-add').prop('disabled', true).text('추가하는 중…');
  api('POST', '/api/trips/' + tripId + '/stays', {
    url: $('#stay-url').val().trim(),
    title: $('#stay-title').val().trim() || null,
    price: numberIn('#stay-price'),
    basePeople: numberIn('#stay-base'),
    extraPrice: numberIn('#stay-extra'),
    amenities: pickedAmenities()
  }).done(function () {
    $('#stay-form')[0].reset();
    $('#stay-amenities .toggle').attr('aria-pressed', false);
    fold($('#stay-preview'));
    showDetails(false);
    previewedKey = null;
    previewHasPhoto = false;
    showToast('숙소를 추가했어요. 친구들 화면에도 바로 보여요.');
    loadBoard();
  }).fail(function (xhr) {
    if (xhr.status !== 401) showToast(ADD_FAILS[xhr.status] || '숙소를 추가하지 못했어요. 다시 눌러 주세요.');
  }).always(function () {
    $('#btn-add').prop('disabled', false);
    paintForm();
  });
}

$(function () {
  $('#stay-form').submit(submitForm);
  $('#btn-stay-details').click(function () { showDetails(true); });
  $('#btn-find').click(function () {
    glideTo($('#stay-form'), 'start');
    $('#stay-url')[0].focus({ preventScroll: true });
  });
  $('#btn-other').click(recommendStays);
  $('#found-types').on('click', '.chip', function () { pickType($(this).data('type') || null); });
  $('#btn-reopen').click(reopenVote);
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
