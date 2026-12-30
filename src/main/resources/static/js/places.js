// 카카오 지도와 장소 목록. 개요(차·모이는 곳), 숙소(후보·찾기·근처), 장보기(근처 마트) 화면이 같이 쓴다

// 카카오 지도 스크립트는 지도를 그리는 화면에서 처음 쓸 때만 받는다. 키가 없는 서버면 실패로 끝나 목록만 남는다.
// autoload=false 로 받고 kakao.maps.load 안에서 써야 한다(카카오 지도 문서, 나중에 받을 때)
function loadKakaoMap() {
  var ready = $.Deferred();
  var key = $('body').data('map-key');
  if (!key) return ready.reject();
  var start = function () { kakao.maps.load(ready.resolve); };
  if (window.kakao && window.kakao.maps) {
    start();
    return ready;
  }
  var script = document.createElement('script');
  script.src = 'https://dapi.kakao.com/v2/maps/sdk.js?autoload=false&appkey=' + encodeURIComponent(key);
  script.onload = start;
  script.onerror = ready.reject;
  document.head.appendChild(script);
  return ready;
}

var CLOSEST_LEVEL = 5; // 카카오 지도는 숫자가 작을수록 가깝다. 5 는 동네 하나

// 휴대폰에서 화면을 내리다 지도에 손가락이 걸리지 않게 붙박이로 시작한다. 길찾기는 이름표를 눌러 카카오맵으로 간다
function fixedMap(box, center) {
  var map = new kakao.maps.Map(box, { center: center, level: CLOSEST_LEVEL });
  letMove(map, false);
  return map;
}

function letMove(map, on) {
  map.setDraggable(on);
  map.setZoomable(on);
}

// 다 찍은 지도를 한눈에 맞추고 바로 아래 줄에 "크게 보기"를 단다. 지도 위에 얹으면 이름표와 길을 가린다.
// 크게 보기나 지도를 누르면 화면 가득 커지고, 그동안만 끌고 키울 수 있다. 닫으면 처음 자리로 돌아온다
// padding 은 이름표가 잘리지 않게 두는 틈 { top, side, bottom }
function fitMap(map, box, bounds, padding) {
  var zoom = new kakao.maps.ZoomControl();
  var button = $('<button type="button" class="link map-open" data-esc>');
  var show = function (big) {
    $(box).add(button).toggleClass('big', big);
    button.attr('aria-expanded', big).text(big ? '닫기' : '크게 보기');
    letMove(map, big);
    if (big) $(window).off('popstate.map').one('popstate.map', function () { show(false); });
    if (big) map.addControl(zoom, kakao.maps.ControlPosition.RIGHT);
    else map.removeControl(zoom);
    map.relayout();
    var top = big ? padding.top + 48 : padding.top;  // 왼쪽 위 닫기 단추에 이름표가 가리지 않게
    map.setBounds(bounds, top, padding.side, padding.bottom, padding.side);
    // 찍은 곳이 하나면 골목까지 당겨져 어디쯤인지 모른다. 동네가 보일 만큼 물러선다
    if (map.getLevel() < CLOSEST_LEVEL) map.setLevel(CLOSEST_LEVEL);
  };
  var open = function () {
    if ($(box).hasClass('big')) return;
    history.pushState(null, '');      // 휴대폰 뒤로 가기가 화면을 떠나지 않고 지도만 닫게
    show(true);
  };
  button.click(function () {
    if ($(box).hasClass('big')) history.back();
    else open();
  });
  kakao.maps.event.addListener(map, 'click', open);
  $(box).next('.map-open').remove();  // 다시 그릴 때 단추가 둘이 되지 않게
  $(box).after(button);
  show($(box).hasClass('big'));       // 크게 보는 사이 누가 고쳐 다시 그려도 닫히지 않게
}

// 이름표를 누르면 카카오맵에서 그 자리가 열린다. spot.url 이 있으면 그 장소 소개로, spot.pick 이 있으면 그 일을 한다
function addMapPin(map, spot, position, className) {
  var link = spot.url
    || 'https://map.kakao.com/link/map/' + encodeURIComponent(spot.label) + ',' + spot.y + ',' + spot.x;
  var pin = spot.pick ? $('<button type="button">').click(spot.pick)
    : $('<a target="_blank" rel="noopener">').attr('href', link);
  pin.addClass(className).text(spot.label);
  if (spot.title) pin.attr({ title: spot.title, 'aria-label': spot.title + ' ' + spot.label });
  // clickable: 이름표를 누른 것이 지도까지 눌러 "크게 보기"를 열지 않게
  new kakao.maps.CustomOverlay({ map: map, position: position, content: pin[0], yAnchor: 1, clickable: true });
}

// 화면에 보일 때 한 번만 부른다. 아래까지 안 내린 사람 몫까지 지도와 길을 부르지 않게
function whenSeen(element, run) {
  var watcher = new IntersectionObserver(function (entries) {
    if (!entries[0].isIntersecting) return;
    watcher.disconnect();
    run();
  });
  watcher.observe(element);
  return watcher;
}

// GET: /api/trips/1/stays/nearby?kind=MART
// -> { "center": { "label", "x", "y" }, "places": [{ "name", "address", "url", "x", "y", "meters": 820 }] }
// 정한 숙소가 없으면 center 가 null 이고 상자째 숨긴다. 마트는 가는 길에 들르게 고를 수 있어 차도 같이 읽는다
var nearbyMarts = null;  // 지금 목록에 보이는 마트. 다른 것(식당·카페)을 보고 있으면 null
function loadNearby(trip, kind) {
  $('#nearby-note').text('숙소 근처를 찾고 있어요.');
  var nearby = api('GET', '/api/trips/' + trip.id + '/stays/nearby?kind=' + kind);
  var cars = kind === 'MART' ? api('GET', '/api/trips/' + trip.id + '/cars') : null;
  return $.when(nearby, cars).done(function (nearbyRes, carsRes) {
    var found = nearbyRes[0];
    $('#nearby').prop('hidden', !found.center);
    if (!found.center) return;
    var from = found.center.label + '에서 가까운 순이에요.';
    $('#nearby-note').text(found.places.length ? from : '10km 안에는 없어요.');
    showPlaces('#nearby', found.places, found.center);
    nearbyMarts = kind === 'MART' ? found.places : null;
    if (nearbyMarts) paintMarts(trip, carsRes[0]);
  }).fail(function () { $('#nearby').prop('hidden', true); });
}

// GET: /api/trips/1/cars/marts
// -> { "goal": "숲속 독채", "marts": [{ "name", "address", "url", "x", "y", "meters": 820, "moreMinutes": 4 }] }
// 장보기 화면. 숙소를 정하기 전이라도 방 지역이 있으면 나온다. 덜 돌아가는 순
function loadMarts(trip) {
  $('#nearby-note').text('가는 길에 있는 마트를 찾고 있어요.');
  var marts = api('GET', '/api/trips/' + trip.id + '/cars/marts');
  $.when(marts, api('GET', '/api/trips/' + trip.id + '/cars')).done(function (martsRes, carsRes) {
    var found = martsRes[0];
    $('#nearby').prop('hidden', !found.goal || !found.marts.length);
    if (!found.goal || !found.marts.length) return;
    var timed = found.marts[0].moreMinutes !== null;
    $('#nearby-note').text(found.goal + (timed ? '까지 가는 길에 덜 돌아가는 순이에요.'
      : '에서 가까운 순이에요. 모이는 곳이나 운전하는 사람이 정해지면 가는 길에 맞춰 골라요.'));
    nearbyMarts = found.marts.map(function (mart) { return $.extend({ why: martWhy(mart.moreMinutes) }, mart); });
    showPlaces('#nearby', nearbyMarts, null);
    paintMarts(trip, carsRes[0]);
  }).fail(function () { $('#nearby').prop('hidden', true); });
}

// 4 -> "들르면 4분 더 걸려요"(장 보는 시간은 빼고 길만)
function martWhy(minutes) {
  if (minutes === null) return '';
  return minutes < 3 ? '지나는 길이에요' : '들르면 ' + minutes + '분 더 걸려요';
}

// 누가 마트를 골랐거나 차가 바뀌었을 때 지도는 두고 단추만 다시
function refreshMarts(trip) {
  if (!nearbyMarts) return;
  api('GET', '/api/trips/' + trip.id + '/cars').done(function (board) { paintMarts(trip, board); });
}

// 떠나기 전이고 차가 있으면 마트마다 "들르기". 하나를 고르면 그 줄에 들를 차가 뜨고 나머지 단추는 사라진다.
// 덜 돌아가는 순이라 대개 앞의 둘에서 고른다. 고른 마트가 뒤에 있으면 거기까지는 편다
var MARTS_SHOWN = 2;
function paintMarts(trip, board) {
  if (!nearbyMarts) return;
  var canStop = board.cars.length > 0 && (!trip.startDate || trip.startDate >= isoDate(new Date()));
  var change = function (method, mart) {
    api(method, '/api/trips/' + trip.id + '/cars/mart', mart).done(function (changed) {
      paintMarts(trip, changed);
      showToast(mart ? '가는 길에 들러요. 개요 지도에도 그려져요.' : '안 들르는 걸로 바꿨어요.');
    }).fail(function (xhr) {
      if (xhr.status !== 401) showToast('바꾸지 못했어요. 다시 눌러 주세요.');
    });
  };
  showPlaceRows('#nearby', nearbyMarts, function (place) {
    if (!canStop) return null;
    if (!board.mart) {
      return $('<button type="button" class="btn small">').text('들르기')
        .attr('aria-label', place.name + ' 가는 길에 들르기')
        .click(function () { change('PUT', { name: place.name, x: place.x, y: place.y }); });
    }
    if (board.mart.name !== place.name || board.mart.x !== place.x) return null;
    return $('<div class="mart-on">').append(
      $('<span class="chip on">').text(memberName(trip, board.mart.driverId) + ' 차가 들러요'),
      $('<button type="button" class="link small">').text('취소').click(function () { change('DELETE'); }));
  });
  var list = $('#nearby-list');
  foldList(list, Math.max(MARTS_SHOWN, list.find('.mart-on').closest('li').index() + 1), '마트', '곳');
}

// 찾은 곳을 번호 붙인 목록과 지도로. box 는 "#nearby"·"#found", center 가 있으면 그 자리도 찍는다
function showPlaces(box, places, center, action) {
  showPlaceRows(box, places, action);
  showPlaceMap(box, places, center);
}

function showPlaceRows(box, places, action) {
  var list = $(box + '-list').empty();
  places.forEach(function (place, i) {
    var name = $('<a class="strong" target="_blank" rel="noopener">').attr('href', place.url)
      .text(place.name + PAGE_ARROW);
    var facts = [place.why || placeFar(place), shortAddress(place.address)].filter(Boolean).join(' · ');
    var words = $('<div>').append(name, $('<p class="muted small">').text(facts));
    var number = $('<span class="place-no" aria-hidden="true">').text(i + 1);
    list.append($('<li>').append(number, words, action ? action(place) : null));
  });
}

// "강원특별자치도 강릉시 사천면 미노리 360-2" -> "강릉시 사천면 미노리 360-2". 도 이름은 다 아는 것이라 줄만 길어진다
function shortAddress(address) {
  return (address || '').replace(/^\S+ (?=\S+[시군] )/, '');
}

function showPlaceMap(box, places, center) {
  var mapBox = $(box + '-map').prop('hidden', true).empty();
  if (!places.length && !center) return;
  loadKakaoMap().done(function () {
    mapBox.prop('hidden', false).empty();
    var spots = places.map(function (place, i) {
      return { label: String(i + 1), url: place.url, x: place.x, y: place.y };
    });
    drawPlaces(mapBox[0], spots, center);
  });
}

function drawPlaces(box, spots, center) {
  var at = function (spot) { return new kakao.maps.LatLng(spot.y, spot.x); };
  var map = fixedMap(box, at(center || spots[0]));
  var bounds = new kakao.maps.LatLngBounds();
  spots.forEach(function (spot) {
    bounds.extend(at(spot));
    addMapPin(map, spot, at(spot), 'map-pin');
  });
  if (center) {
    bounds.extend(at(center));
    addMapPin(map, center, at(center), 'map-pin goal');
  }
  fitMap(map, box, bounds, { top: 48, side: 72, bottom: 24 });
}

// 70 -> "우리 차로 평균 1시간 10분". 차를 가져오는 친구들 출발 동네에서 잰 편도 평균이다
function carTime(minutes) {
  var hours = Math.floor(minutes / 60);
  var rest = minutes % 60;
  return '우리 차로 평균 ' + [hours ? hours + '시간' : '', rest ? rest + '분' : ''].filter(Boolean).join(' ');
}

var WALK_LIMIT = 1000;      // 이보다 멀면 장 본 것을 들고 걷기 힘들다(m)
var WALK_PER_MINUTE = 50;   // 어른은 1분에 67m 쯤인데, 길은 곧은 거리보다 1.3배쯤 길다

// "우리 차로 평균 1시간 10분" 또는 "820m · 걸어서 17분쯤"·"3.2km"
function placeFar(place) {
  if (place.minutes) return carTime(place.minutes);
  if (place.meters === null) return '';
  if (place.meters > WALK_LIMIT) return (place.meters / 1000).toFixed(1) + 'km';
  return place.meters + 'm · 걸어서 ' + Math.ceil(place.meters / WALK_PER_MINUTE) + '분쯤';
}
