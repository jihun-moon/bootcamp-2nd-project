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

// 다 찍은 지도를 한눈에 맞추고 바로 아래 줄에 "지도 움직이기"를 단다. 지도 위에 얹으면 이름표와 길을 가린다.
// 누른 동안만 끌고 키울 수 있고, 다시 누르면 처음 자리로 돌아온다
// padding 은 이름표가 잘리지 않게 두는 틈 { top, side, bottom }
function fitMap(map, box, bounds, padding) {
  var fit = function () {
    map.setBounds(bounds, padding.top, padding.side, padding.bottom, padding.side);
    // 찍은 곳이 하나면 골목까지 당겨져 어디쯤인지 모른다. 동네가 보일 만큼 물러선다
    if (map.getLevel() < CLOSEST_LEVEL) map.setLevel(CLOSEST_LEVEL);
  };
  var moving = false;
  var button = $('<button type="button" class="link map-move">').text('지도 움직이기').click(function () {
    moving = !moving;
    $(box).toggleClass('moving', moving);
    letMove(map, moving);
    button.text(moving ? '처음 자리로' : '지도 움직이기');
    if (!moving) fit();
  });
  fit();
  $(box).removeClass('moving').next('.map-move').remove();  // 다시 그릴 때 단추가 둘이 되지 않게
  $(box).after(button);
}

// 이름표를 누르면 카카오맵에서 그 자리가 열린다. spot.url 이 있으면 그 장소 소개로
function addMapPin(map, spot, position, className) {
  var link = spot.url
    || 'https://map.kakao.com/link/map/' + encodeURIComponent(spot.label) + ',' + spot.y + ',' + spot.x;
  var pin = $('<a target="_blank" rel="noopener">').attr({ href: link, 'class': className }).text(spot.label);
  new kakao.maps.CustomOverlay({ map: map, position: position, content: pin[0], yAnchor: 1 });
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
// 정한 숙소가 없으면 center 가 null 이고 상자째 숨긴다
function loadNearby(tripId, kind) {
  var note = $('#nearby-note').text('숙소 근처를 찾고 있어요.');
  return api('GET', '/api/trips/' + tripId + '/stays/nearby?kind=' + kind).done(function (found) {
    $('#nearby').prop('hidden', !found.center);
    if (!found.center) return;
    note.text(found.places.length ? found.center.label + '에서 가까운 순이에요.' : '10km 안에는 없어요.');
    showPlaces('#nearby', found.places, found.center);
  }).fail(function () { $('#nearby').prop('hidden', true); });
}

// 찾은 곳을 번호 붙인 목록과 지도로. box 는 "#nearby"·"#found", center 가 있으면 그 자리도 찍는다
function showPlaces(box, places, center, action) {
  var list = $(box + '-list').empty();
  places.forEach(function (place, i) {
    var name = $('<a class="strong" target="_blank" rel="noopener">').attr('href', place.url).text(place.name + ' ↗');
    var facts = [placeFar(place), place.address].filter(Boolean).join(' · ');
    var words = $('<div>').append(name, $('<p class="muted small">').text(facts));
    var number = $('<span class="place-no" aria-hidden="true">').text(i + 1);
    list.append($('<li>').append(number, words, action ? action(place) : null));
  });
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
  fitMap(map, box, bounds, { top: 48, side: 40, bottom: 24 });
}

// "차로 평균 1시간 10분" 또는 "820m"·"3.2km"
function placeFar(place) {
  if (place.minutes) {
    var hours = Math.floor(place.minutes / 60);
    var rest = place.minutes % 60;
    return '차로 평균 ' + [hours ? hours + '시간' : '', rest ? rest + '분' : ''].filter(Boolean).join(' ');
  }
  if (place.meters === null) return '';
  return place.meters < 1000 ? place.meters + 'm' : (place.meters / 1000).toFixed(1) + 'km';
}
