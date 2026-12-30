// 역할 보드: 역할 칸마다 사람 카드. 카드를 누르거나(휴대폰) 끌어 옮기면(PC) 서버에 저장하고, 다른 사람이 옮기면(SSE roles) 다시 그린다
var tripId = $('body').data('trip-id');
var UNASSIGNED = -1; // 역할 id 는 1 부터라 겹치지 않는다
var MOVED_MARK_MS = 1500;
var STAMP_MS = 2200;
var TRAVEL_WAIT_MS = 1500;
var MAX_ROLES = 12;    // 서버 RoleService.MAX_ROLES 와 같다
var MAX_CAPACITY = 8;  // 서버 RoleDto.SaveRequest @Max(8) 과 같다
var MAX_TASKS = 5;     // 서버 RoleDto.SaveRequest tasks @Size(max = 5) 와 같다
var MIN_ANSWERS = 2;   // 서버 RoleService.AUTO_MIN_ANSWERS 와 같다
var STAMPED_KEY_PREFIX = 'tripmate.stamped.';  // "확정" 도장을 이 휴대폰에서 봤는지(localStorage, 뒤에 방 번호)

var trip = null;
var board = { roles: [], assignments: [] };
var dragging = null;
var picking = null; // 역할 고르기 창을 연 사람
var justMoved = null;
var editing = null; // 고치는 중인 역할. null 이면 새로 추가
var travel = null; // 마지막으로 센 이동·회비 근거. 역할이 바뀌면 운전하는 차가 달라지니 새로 센다
var travelTimer = null;

// 미배정까지 넣은 칸 목록. 칸마다 그 칸에 있는 카드를 같이 담는다
function columns() {
  var unassigned = { id: UNASSIGNED, title: '역할 없는 친구', required: false, capacity: 0, tasks: [] };
  return board.roles.concat([unassigned]).map(function (role) {
    return { role: role, cards: cardsIn(role.id) };
  });
}

// 칸에 든 사람 카드. 미배정 칸은 배정 줄이 없는 사람
function cardsIn(roleId) {
  if (roleId === UNASSIGNED) {
    var assigned = board.assignments.map(function (a) { return a.memberId; });
    return appMembersOf(trip).filter(function (m) { return assigned.indexOf(m.id) < 0; })
      .map(function (m) { return { member: m, reasons: [] }; });
  }
  return board.assignments.filter(function (a) { return a.roleId === roleId; })
    .map(function (a) { return { member: findMember(trip, a.memberId), reasons: a.reasons }; });
}

function render() {
  var box = $('#board').empty();
  var isHost = findMe(trip).host;
  renderWait(isHost);
  renderMine();
  $('#btn-card, #travel-box').prop('hidden', !board.assignments.length);
  // 누를 때마다 친구 모두에게 알림이 간다. 방장만
  $('#btn-copy').prop('hidden', !isHost || !board.assignments.length);
  var sections = columns().map(function (col) { return columnSection(col, isHost); });
  var unassigned = sections.pop().addClass('unassigned'); // 역할 칸들 아래에 한 줄로 넓게
  box.append(sections);
  if (isHost) box.append(rareButtons());
  box.append(unassigned);
  // 아직 아무도 역할이 없을 때만. 두 명이 답하기 전에는 눌러도 나눌 것이 없어 숨긴다
  var answered = trip.members.filter(function (m) { return m.surveyDone; }).length;
  $('#btn-recommend').prop('hidden', !isHost || board.assignments.length > 0 || answered < MIN_ANSWERS);
}

// 역할 추가와 다시 추천받기는 가끔 하는 일이라 보드 끝 빈 칸에 글자로 둔다.
// 다시 추천은 손으로 옮긴 것까지 갈아엎으니 "결과 카드" 옆에 나란히 두지 않는다
function rareButtons() {
  var again = $('<button type="button" class="link">').text('다시 추천받기').click(askRecommend);
  return $('<section class="column dashed add-role">').append(
    $('<button type="button" class="link">').text('+ 역할 추가').click(function () { openEditor(null); }),
    board.assignments.length ? again : null);
}

// 예) 나는 여행 DJ · 플레이리스트
function renderMine() {
  var mine = board.assignments.find(function (a) { return a.memberId === trip.meId; });
  var role = mine && board.roles.find(function (r) { return r.id === mine.roleId; });
  $('#board-mine').prop('hidden', !role);
  if (!role) return;
  var tasks = role.tasks && role.tasks.length ? ' · ' + role.tasks.join(' · ') : '';
  $('#board-mine').text('나는 ' + role.title + tasks);
}

// 배정이 하나도 없으면 칸마다 "꼭 한 명은" 경고만 보여 고장 난 줄 안다. 언제 정해지는지 알려 준다.
// 정해진 뒤에도 답 안 한 사람이 있으면 그 사람 답에 따라 바뀔 수 있다고 알린다
// 예) 설문 6/8명으로 나눈 거예요. 예린, 시우 님이 답하면 저절로 다시 맞춰요.
function renderWait(isHost) {
  var people = appMembersOf(trip);
  var left = people.filter(function (m) { return !m.surveyDone; });
  var answered = people.length - left.length;
  var names = shortNames(left.map(function (m) { return m.name; }));
  var text = '';
  if (board.assignments.length) {
    if (left.length) {
      text = '설문 ' + answered + '/' + people.length + '명으로 나눈 거예요.';
      // 다녀온 뒤에 온 답으로는 다시 나누지 않는다
      if (!isTripOver(trip)) text += ' ' + names + ' 님이 답하면 저절로 다시 맞춰요.';
    }
  } else if (answered < MIN_ANSWERS) {
    text = '설문 ' + answered + '/' + people.length + '명';
    text += isTripOver(trip) ? '이라 역할을 안 나눴어요.' : '. ' + MIN_ANSWERS + '명만 답하면 역할이 저절로 나뉘어요.';
  } else if (isHost) {
    text = '아직 아무도 역할이 없어요. 위 "설문으로 추천받기"를 누르거나 카드를 눌러 정해요.';
  } else {
    text = '아직 아무도 역할이 없어요. ' + (isClosed() ? AFTER_TRIP_HOST_ONLY : '카드를 눌러 옮길 수 있어요.');
  }
  $('#board-wait').text(text).prop('hidden', !text).toggleClass('strong', !board.assignments.length);
}

// 모두 역할이 하나씩 있는데 필수 칸이 비었다. 둘이 가는 방이면 채울 사람이 없으니 빨간 경고 대신 같이 하자고 한다
function everyoneBusy() {
  return cardsIn(UNASSIGNED).length === 0;
}

// 역할 칸 하나: 이름·필수·정원, 할 일, 사람 카드. 카드를 끌어다 놓으면 이 칸으로 옮긴다(PC)
function columnSection(col, isHost) {
  var role = col.role;
  var title = $('<h3>').text(role.title);
  if (role.required) title.append($('<span class="tag">').text('필수'));
  if (role.capacity > 0) title.append($('<span class="tag">').text(col.cards.length + '/' + role.capacity));
  if (isHost && role.id !== UNASSIGNED) {
    title.append(editButton($('<button type="button">'), role.title)
      .on('click', function () { openEditor(role); }));
  }

  var needsSomeone = role.required && !col.cards.length && board.assignments.length > 0 && !everyoneBusy();
  var section = $('<section class="column">')
    .toggleClass('empty-required', needsSomeone)
    .toggleClass('empty', !role.required && col.cards.length === 0 && board.assignments.length > 0)
    .append(title);
  if (role.tasks.length) section.append($('<p class="muted small">').text(role.tasks.join(' · ')));

  var list = $('<ul class="stack">').appendTo(section);
  col.cards.forEach(function (c) { list.append(memberCard(c)); });
  if (!col.cards.length && role.id !== UNASSIGNED) {
    var emptyText = role.required ? '꼭 한 명은 있어야 해요' : '비어 있어요';
    if (role.required && everyoneBusy()) emptyText = '사람이 모자라요. 다 같이 해요';
    // 총무는 맡길 만한 사람이 손님뿐이면 저절로 안 채운다. 누가 채우는지 알려 준다
    if (role.hostOnly) emptyText = isHost ? '친구 카드를 눌러 맡겨 주세요' : '방장이 맡길 사람을 골라요';
    // 배정 전에는 맨 위 안내 한 줄로 충분하다. 칸마다 같은 말을 되풀이하지 않는다
    if (board.assignments.length) list.append($('<li class="muted small">').text(emptyText));
  }

  if (role.id !== UNASSIGNED) section.append(takeButton(col));

  // 모두 역할이 있으면 빈 칸이다. 끌어다 뺄 수 있는 PC 에서만 남긴다(style.css)
  if (!col.cards.length && role.id === UNASSIGNED) {
    section.addClass('drop-only');
    list.append($('<li class="muted small">').text('카드를 여기로 끌어 놓으면 역할에서 빠져요'));
  }

  section.on('dragover', function (e) { e.preventDefault(); });
  section.on('drop', function () {
    var memberId = dragging;
    dragging = null;
    moveTo(memberId, role.id);
  });
  return section;
}

// 역할마다 단추 하나: 내 것이면 취소, 빈자리면 내가 할게. 자리가 찼으면 단추가 없고, 바꾸기는 그 친구 카드를 눌러서 한다
function takeButton(col) {
  var role = col.role;
  var mine = col.cards.some(function (card) { return card.member.id === trip.meId; });
  if (isClosed() || isHostOnly(role.id) || !mine && col.cards.length >= role.capacity) return $();
  var button = $('<button type="button" class="btn small take-role">');
  if (mine) return button.text('취소').click(function () { moveTo(trip.meId, UNASSIGNED); });
  return button.text('내가 할게').click(function () { moveTo(trip.meId, role.id); });
}

// 나와 그 친구 가운데 한쪽만 역할이 있으면 바꾸기가 아니라 넘겨받기·넘겨주기다
function swapLabel(memberId) {
  if (currentRoleOf(trip.meId) === UNASSIGNED) return '내가 대신 할게';
  return currentRoleOf(memberId) === UNASSIGNED ? '내 역할 넘기기' : '나와 역할 바꾸기';
}

function askSwap(memberId) {
  var name = memberName(trip, memberId);
  var ask = { '내가 대신 할게': name + ' 님이 하던 일을 내가 할까요?', '내 역할 넘기기': '내 역할을 ' + name + ' 님에게 넘길까요?',
    '나와 역할 바꾸기': name + ' 님과 역할을 바꿀까요?' }[swapLabel(memberId)];
  askConfirm(ask, '바꾸기').done(function () { swapWith(memberId); });
}

// POST: /api/trips/1/roles/assignments/2/swap  { "myVersion": 0, "version": 3 }   역할이 없는 쪽은 null
function swapWith(memberId) {
  var body = { myVersion: versionOf(trip.meId), version: versionOf(memberId) };
  api('POST', '/api/trips/' + tripId + '/roles/assignments/' + memberId + '/swap', body).done(function (res) {
    board = res;
    smoothly(render);
    // 총무를 넘기고 나면 되돌릴 권한도 같이 넘어간다
    var undo = isHostOnly(currentRoleOf(memberId)) ? null : function () { swapWith(memberId); };
    showToast('바꿨어요.', undo);
  }).fail(function (xhr) {
    if (xhr.status !== 409) return;
    loadBoard();
    showToast('그사이 역할이 바뀌었어요. 다시 봐 주세요.');
  });
}

function versionOf(memberId) {
  var assignment = board.assignments.find(function (each) { return each.memberId === memberId; });
  return assignment ? assignment.version : null;
}

// 카드 전체가 단추라 휴대폰은 눌러서, 키보드는 Tab·Enter 로 옮긴다. 끌기는 PC 용으로 같이 둔다
function memberCard(card) {
  var member = card.member;
  var name = $('<div class="strong">').text(member.name);
  if (member.id === trip.meId) name.append($('<span class="tag me">').text('나'));
  if (!member.surveyDone) name.append($('<span class="tag">').text('설문 전'));

  var button = $('<button type="button" class="member-card">').append(name);
  if (card.reasons.length) button.append($('<div class="muted small">').text(card.reasons.join(', ')));
  var wished = board.wishes.find(function (each) { return each.memberId === member.id; });
  if (wished) button.append($('<div class="small wish">').text('“' + wished.wish + '”'));
  button.on('click', function () { openPicker(member.id); });

  var item = $('<li class="card" draggable="true">').toggleClass('moved', member.id === justMoved)
    .css('view-transition-name', 'member-' + member.id).append(button);   // 옮기면 새 칸으로 미끄러진다
  item.on('dragstart', function () { dragging = member.id; });
  return item;
}

function currentRoleOf(memberId) {
  var assignment = board.assignments.find(function (a) { return a.memberId === memberId; });
  return assignment ? assignment.roleId : UNASSIGNED;
}

// 총무는 남이 낸 돈도 적고 지울 수 있어 방장이나 지금 총무만 바꾼다. 서버도 막지만(403) 누르기 전에 알려 준다
var TREASURER_HOST_ONLY = '총무는 남의 돈도 적을 수 있어서 방장이나 지금 총무만 바꿔요.';
function isHostOnly(roleId) {
  var role = board.roles.find(function (each) { return each.id === roleId; });
  return !!role && role.hostOnly && !findMe(trip).host;
}

// 다녀온 뒤에는 방장만 바꾼다. 운전이 바뀌면 끝난 기름값 정산이 달라진다. 서버도 막는다(403)
var AFTER_TRIP_HOST_ONLY = '다녀온 뒤에는 방장만 역할을 바꿔요.';
function isClosed() {
  return isTripOver(trip) && !findMe(trip).host;
}

// 역할 고르기 창. 정원이 찬 칸도 고를 수 있게 둔다(서버도 막지 않는다). 손으로 한 명 더 넣는 건 사람 판단이다
function openPicker(memberId) {
  if (isClosed()) return showToast(AFTER_TRIP_HOST_ONLY);
  var now = currentRoleOf(memberId);
  if (isHostOnly(now)) {
    return showToast(memberId === trip.meId ? '넘겨줄 친구 카드를 누르면 총무를 넘길 수 있어요.' : TREASURER_HOST_ONLY);
  }
  picking = memberId;
  $('#picker-title').text(memberName(trip, memberId) + ' 님을 어디로 옮길까요?');

  var list = $('#picker-options').empty();
  if (memberId !== trip.meId && currentRoleOf(trip.meId) !== now) {
    list.append($('<li>').append($('<button type="button" class="choice">').text(swapLabel(memberId))
      .on('click', function () {
        closePicker();
        askSwap(memberId);
      })));
  }
  columns().forEach(function (col) {
    var role = col.role;
    var count = (role.capacity > 0) ? col.cards.length + '/' + role.capacity : col.cards.length + '명';
    if (role.capacity > 0 && col.cards.length >= role.capacity) count += ' · 가득';
    if (isHostOnly(role.id)) count = '방장만 정해요';
    if (role.id === now) count = '지금 여기';
    var option = $('<button type="button" class="choice between">')
      .append($('<span>').text(role.title), $('<span class="muted small">').text(count))
      .prop('disabled', role.id === now || isHostOnly(role.id))
      .on('click', function () {
        closePicker();
        moveTo(memberId, role.id);
      });
    list.append($('<li>').append(option));
  });
  var dialog = $('#role-picker')[0];
  $(dialog).removeClass('closing');
  if (!dialog.open) dialog.showModal();
}

function closePicker() {
  picking = null;
  closeDialog($('#role-picker')[0]);
}

// 역할 편집 창. role 이 없으면 새로 추가
function openEditor(role) {
  editing = role;
  $('#editor-title').text(role ? '역할 수정' : '역할 추가');
  $('#role-title').val(role ? role.title : '');
  $('#role-capacity').val(role ? role.capacity : 1);
  $('#role-required').prop('checked', role ? role.required : false);
  $('#role-tasks').val(role ? role.tasks.join(', ') : '');
  $('#btn-role-delete').prop('hidden', !role);
  $('#role-error').prop('hidden', true);
  $('#role-editor')[0].showModal();
}

// POST: /api/trips/1/roles     { "title": "설거지", "required": false, "capacity": 2, "tasks": ["저녁 설거지"] }
// PATCH: /api/trips/1/roles/7  같은 칸
function saveRole(e) {
  e.preventDefault();
  var tasks = $('#role-tasks').val().split(',').map(function (t) { return t.trim(); }).filter(Boolean);
  if (tasks.length > MAX_TASKS) {
    $('#role-error').text('할 일은 ' + MAX_TASKS + '개까지 적을 수 있어요.').prop('hidden', false);
    return;
  }
  var body = {
    title: $('#role-title').val().trim(),
    required: $('#role-required').prop('checked'),
    capacity: Number($('#role-capacity').val()),
    tasks: tasks
  };
  var request = editing
    ? api('PATCH', '/api/trips/' + tripId + '/roles/' + editing.id, body)
    : api('POST', '/api/trips/' + tripId + '/roles', body);
  $('#btn-role-save').prop('disabled', true);
  request.done(function (res) {
    board = res;
    render();
    closeDialog($('#role-editor')[0]);
  }).fail(function (xhr) {
    if (xhr.status === 401) return;
    var limits = '이름은 30자, 사람은 ' + MAX_CAPACITY + '명, 할 일은 20자씩 ' + MAX_TASKS + '개까지 적을 수 있어요. '
      + '역할은 ' + MAX_ROLES + '개까지예요.';
    $('#role-error').text(xhr.status === 400 ? limits : '저장하지 못했어요. 다시 눌러 주세요.').prop('hidden', false);
  }).always(function () { $('#btn-role-save').prop('disabled', false); });
}

// DELETE: /api/trips/1/roles/7  -> 204. 그 역할에 있던 사람은 미배정으로
function deleteRole() {
  var ask = "'" + editing.title + "' 역할을 삭제할까요? 이 역할에 있던 사람은 '역할 없는 친구' 칸으로 가요.";
  askConfirm(ask, '삭제', true).done(function () {
    api('DELETE', '/api/trips/' + tripId + '/roles/' + editing.id).done(function () {
      closeDialog($('#role-editor')[0]);
      loadBoard();
    }).fail(function (xhr) {
      if (xhr.status !== 401) $('#role-error').text('삭제하지 못했어요. 다시 눌러 주세요.').prop('hidden', false);
    });
  });
}

// 역할이 정해진 걸 이 방에서 처음 볼 때 보드에 "확정" 도장이 쾅. 같은 휴대폰에서 다시 열면 안 찍는다
function stampOnce() {
  if (!board.assignments.length) return;
  var key = STAMPED_KEY_PREFIX + tripId;
  try {
    if (localStorage.getItem(key)) return;
    localStorage.setItem(key, '1');
  } catch (e) {
    return; // 저장소가 막힌 창은 열 때마다 찍히지 않게 아예 안 찍는다
  }
  if (REDUCE_MOTION) return;
  var stamp = $('<div class="stamp" aria-hidden="true">').text('확정');
  $('#board').css('position', 'relative').append(stamp);
  buzz(STAMP_BUZZ);
  setTimeout(function () { stamp.remove(); }, STAMP_MS);
}

// GET: /api/trips/1/roles
// -> { "roles": [{ "id", "title", ..., "hostOnly" }], "assignments": [{ "roleId", "memberId", "reasons", "version" }] }
function loadBoard() {
  return api('GET', '/api/trips/' + tripId + '/roles').done(function (res) {
    board = res;
    render();
    stampOnce();
    // 창을 연 사이 누가 옮겼으면 칸 인원이 바뀌었으니 창도 새로 그린다
    if (picking !== null) openPicker(picking);
  });
}

// PATCH: /api/trips/1/roles/assignments/2  { "roleId": 4, "version": 0 }
// 내가 본 version 이 서버와 다르면 그 사이 누가 옮긴 것이라 409. 최신 보드로 바꾸고 알려 준다
function moveTo(memberId, roleId) {
  var before = currentRoleOf(memberId);
  if (memberId === null || before === roleId) return;
  if (isClosed()) return showToast(AFTER_TRIP_HOST_ONLY);
  if (isHostOnly(before) || isHostOnly(roleId)) return showToast(TREASURER_HOST_ONLY);
  var prev = board.assignments.find(function (a) { return a.memberId === memberId; });

  api('PATCH', '/api/trips/' + tripId + '/roles/assignments/' + memberId, {
    roleId: roleId === UNASSIGNED ? null : roleId,
    version: prev ? prev.version : null
  }).done(function (res) {
    board = res;
    showToast(movedMessage(memberId, roleId), function () { moveTo(memberId, before); });
    // 휴대폰은 칸이 세로로 하나씩이라 옮긴 카드가 화면 밖으로 간다. 잠깐 칠하고 그 칸까지 내려 준다
    justMoved = memberId;
    smoothly(function () {
      render();
      var card = $('#board .card.moved')[0];
      if (card) card.scrollIntoView({ block: 'nearest' });
    });
    setTimeout(function () {
      if (justMoved !== memberId) return;
      justMoved = null;
      $('#board .card.moved').removeClass('moved');
    }, MOVED_MARK_MS);
  }).fail(function (xhr) {
    if (xhr.status === 409) {
      loadBoard();
      showToast('다른 사람이 먼저 옮겼어요. 새로 불러왔으니 다시 옮겨 주세요.');
    } else if (xhr.status !== 401) {
      showToast('옮기지 못했어요. 다시 해 주세요.');
    }
  });
}

// 예) 도윤 님을 운전으로 옮겼어요. / 도윤 님을 역할에서 뺐어요.
function movedMessage(memberId, roleId) {
  var role = board.roles.find(function (each) { return each.id === roleId; });
  var name = memberName(trip, memberId) + ' 님을 ';
  return role ? name + '"' + role.title + '" 칸으로 옮겼어요.' : name + '역할에서 뺐어요.';
}

function askRecommend() {
  var button = $(this);
  // 추천한 카드에는 늘 까닭이 붙는다. 까닭이 없는 카드는 손으로 옮긴 것이라 삭제 전에 묻는다
  var movedByHand = board.assignments.some(function (card) { return !card.reasons.length; });
  if (!movedByHand) return recommend(button);
  askConfirm('손으로 옮긴 역할까지 지우고 설문대로 다시 추천받을까요?', '다시 추천받기')
    .done(function () { recommend(button); });
}

// POST: /api/trips/1/roles/recommend   방장만. 손으로 옮긴 것까지 지우고 설문으로 다시 짠다
function recommend(button) {
  var label = button.text();
  button.prop('disabled', true).text('계산 중…');
  return api('POST', '/api/trips/' + tripId + '/roles/recommend')
    .done(function (res) {
      board = res;
      render();
      // 차가 없고 돈 관리는 다들 쉬겠다는 방은 눌러도 빈 칸 그대로다. 고장 난 줄 알지 않게 다음에 할 일을 말한다
      if (!res.assignments.length) showToast('저절로 맡길 사람을 못 찾았어요. 친구 카드를 눌러 정해 주세요.');
    })
    .always(function () { button.prop('disabled', false).text(label); });
}

// GET: /api/trips/1/roles/travel
// -> { "message": null, "goal": "숲속 독채 펜션", "legs": [{ "name", "driver", "km", "minutes", "toll", "fuel", "note" }],
//      "perPerson": 6000, "fuelPrice": 1700, "fuelSource": "어림값", "kmPerLiter": 12, "tips": [] }
function loadTravel() {
  if (!travel) $('#travel').text('계산 중이에요…');
  $('#btn-travel').prop('hidden', true);
  return api('GET', '/api/trips/' + tripId + '/roles/travel')
    .done(function (res) {
      travel = res;
      renderTravel();
    })
    // 역할이 바뀔 때마다 저절로 다시 계산하니 단추는 못 불러왔을 때만 있으면 된다
    .fail(function () {
      if (!travel) $('#travel').text('계산하지 못했어요.');
      $('#btn-travel').prop('hidden', false);
    });
}

// 카드를 연달아 옮길 때마다 길찾기를 부르지 않게 멈춘 뒤 한 번만 센다
function loadTravelSoon() {
  clearTimeout(travelTimer);
  travelTimer = setTimeout(loadTravel, TRAVEL_WAIT_MS);
}

function renderTravel() {
  var box = $('#travel').empty();
  if (!travel) return;
  if (travel.message) {
    box.append($('<p class="hint">').text(travel.message));
    return;
  }
  var list = $('<ul class="stack">').appendTo(box);
  // 여덟 명이 다 차가 있으면 안 가져갈 차까지 여덟 장이 뜬다. 운전하는 차만 먼저 보이고 나머지는 접는다
  var driving = travel.legs.filter(function (leg) { return leg.driver; });
  var parked = travel.legs.filter(function (leg) { return !leg.driver; });
  driving.concat(parked).forEach(function (leg) { list.append(legItem(leg)); });
  if (driving.length) foldList(list, driving.length, '안 가져가는 차', '대');

  var sharedCars = travel.legs.filter(function (l) { return l.perRider !== null; }).length;
  if (sharedCars > 1) {
    box.append($('<p class="muted small">').text('차마다 거리가 달라서 1인 교통비도 달라요. 같은 차에 탄 사람끼리 나눠요.'));
  } else if (travel.perPerson !== null) {
    box.append(splitChoices());
    var basis = '왕복 기름값과 통행료를 ' + trip.members.length + '명이 나눈 돈이에요. 운전 수고비는 따로 정해 주세요.';
    box.append($('<p class="muted small">').text(basis));
  }
  travel.tips.forEach(function (t) { box.append($('<p class="notice">').text(t)); });
  var note = travel.goal + '까지 잰 값 · 길·통행료: 카카오모빌리티 · 휘발유 ' + won(travel.fuelPrice) + '/L(' + travel.fuelSource + ')'
    + ' · 연비 ' + travel.kmPerLiter + 'km/L로 계산';
  box.append($('<p class="muted small">').text(note));
}

// 차 한 대: 누가 몰고, 편도 거리·시간·기름값·통행료. 차를 나눴으면 이 차에 탄 사람 1인 몫까지
function legItem(leg) {
  var name = $('<div class="strong">').text(leg.name);
  if (leg.driver) name.append($('<span class="tag">').text('운전'));
  var item = $('<li class="card">').append(name);
  if (leg.km === null) {
    item.append($('<div class="muted small">').text(leg.note));
  } else {
    // 출발 ●── 62km · 1시간 10분 ──● 가평
    item.append($('<div class="leg-line small">').append($('<span>').text('출발'),
      $('<b>').text(leg.km + 'km · ' + minutesText(leg.minutes)), $('<span>').text(trip.destination)),
      $('<div class="muted small">').text('편도 기름 ' + won(leg.fuel) + ' · 통행료 ' + won(leg.toll)));
  }
  if (leg.perRider !== null) item.append($('<div class="small">').text(perRiderText(leg)));
  return item;
}

// 이 차에 탄 사람끼리 나눈 값. 방 규칙이 "운전한 사람은 빼고"면 운전자 뺀 값 하나만
function perRiderText(leg) {
  var head = '이 차 ' + (leg.riderIds.length + 1) + '명 · 왕복 1인 ';
  var exempt = trip.rules.driverPaysFuel === false && leg.perPassenger !== null;
  if (exempt) return head + won(leg.perPassenger) + ' (운전자 빼고)';
  if (leg.perPassenger === null) return head + won(leg.perRider);
  // 줄이 바뀌면 괄호째 넘어가게 안쪽은 끊기지 않는 빈칸(\u00a0)으로 잇는다
  return head + won(leg.perRider) + ' (운전자\u00a0빼면\u00a0' + won(leg.perPassenger) + ')';
}

// "운전한 사람도 기름값 내?"를 단톡방에서 따지지 않게 두 기준을 나란히 둔다. 고르는 건 그룹 몫.
// 방 규칙(운전한 사람 기름값)을 정했으면 그쪽 칸을 "우리 규칙"으로 칠한다
function splitChoices() {
  var rule = trip.rules.driverPaysFuel;
  var split = $('<div class="split">');
  split.append(splitChoice('모두 나누면', travel.perPerson, rule === true));
  if (travel.perPassenger !== null) split.append(splitChoice('운전한 사람은 빼고', travel.perPassenger, rule === false));
  return split;
}

function splitChoice(label, amount, chosen) {
  return $('<p>').toggleClass('chosen', chosen)
    .append($('<span class="muted small">').text(chosen ? '우리 규칙 · ' + label : label), $('<b>').text(won(amount)));
}

// 단톡방에 붙여 넣을 글. 링크는 방 주소 대신 초대 링크라 아직 안 들어온 사람도 눌러서 들어온다
function resultText() {
  var lines = ['[' + trip.title + '] 역할'];
  columns().forEach(function (col) {
    if (col.role.id === UNASSIGNED) return;
    var names = col.cards.map(function (c) { return c.member.name; });
    // 꼭 있어야 하는 칸이 아니면(차 없는 모임의 운전 등) 빈 칸은 글에 안 넣는다
    if (!names.length && !col.role.required) return;
    lines.push(col.role.title + ': ' + (names.length ? names.join(', ') : '(비어 있음)'));
  });
  var notYet = appMembersOf(trip).filter(function (m) { return !m.surveyDone; }).map(function (m) { return m.name; });
  if (notYet.length) lines.push('설문 아직: ' + notYet.join(', '));
  if (travel && travel.perPerson !== null) lines.push(travelShareLine());
  var rules = rulesText(trip.rules);
  if (rules) lines.push('규칙: ' + rules);
  lines.push('TripMate에서 정했어요 ' + location.origin + '/join/' + trip.inviteCode);
  return lines.join('\n');
}

// 1인 교통비 한 줄. 규칙을 정했으면 그 값 하나만, 안 정했으면 두 기준을 다
function travelShareLine() {
  var rule = trip.rules.driverPaysFuel;
  if (rule === false && travel.perPassenger !== null) {
    return '1인 교통비 약 ' + won(travel.perPassenger) + ' (운전한 사람은 빼고, 기름값·통행료 왕복)';
  }
  if (rule === true) return '1인 교통비 약 ' + won(travel.perPerson) + ' (모두 나눠서, 기름값·통행료 왕복)';
  var line = '1인 교통비 약 ' + won(travel.perPerson) + ' (기름값·통행료 왕복)';
  if (travel.perPassenger !== null) line += ', 운전자 빼면 ' + won(travel.perPassenger);
  return line;
}

function sendResult() {
  tellFriends(trip, 'ROLES_SET', resultText());
}

// 역할 결과 카드(폭 1080 그림). 글은 단톡방에서 길게 늘어져 안 읽히는데 그림은 한눈에 보이고,
// 아직 설문 안 한 친구도 "나만 없네"로 들어온다. 바닥 주소가 다음 방을 부른다
var CARD = {
  width: 1080, pad: 72, top: 560, rowHeight: 190, photo: 128, shade: 360,
  font: IMAGE_FONT, ink: IMAGE_COLORS.ink, muted: IMAGE_COLORS.muted, accent: IMAGE_COLORS.accent
};

// 역할 이름에 맞는 사진(테스트 카드와 같은 넷). 더한 역할(설거지 등)은 기록형 사진
var ROLE_PHOTO = [['운전', 'drive'], ['총무', 'money'], ['장보기', 'bbq'], ['요리', 'bbq'], ['고기', 'bbq']];
function rolePhoto(title) {
  var hit = ROLE_PHOTO.find(function (p) { return title.indexOf(p[0]) >= 0; });
  return '/img/role/' + (hit ? hit[1] : 'photo') + '.jpg';
}

// 긴 방 이름·여러 이름은 글자 크기를 줄여 맞춘다. fillText 의 maxWidth 로 폭만 줄이면 글자가 옆으로 눌린다
// spot: 자리와 폭 { left, baseline, maxWidth }, font: 굵기와 크기 범위 { weight, size, minSize }
function fitText(ctx, text, spot, font) {
  var size = font.size;
  while (size > font.minSize) {
    ctx.font = font.weight + ' ' + size + 'px ' + CARD.font;
    if (ctx.measureText(text).width <= spot.maxWidth) break;
    size -= 2;
  }
  ctx.font = font.weight + ' ' + size + 'px ' + CARD.font;
  ctx.fillText(cutToWidth(ctx, text, spot.maxWidth), spot.left, spot.baseline);
}

// 가장 작은 글씨로도 넘치면 옆으로 누르지 않고 끝을 "…"로 자른다(백 자 방 이름, 서른 명 이름 줄)
function cutToWidth(ctx, text, maxWidth) {
  if (ctx.measureText(text).width <= maxWidth) return text;
  var letters = Array.from(text);
  while (letters.length && ctx.measureText(letters.join('') + '…').width > maxWidth) letters.pop();
  return letters.join('') + '…';
}

function drawRoleCard() {
  var rows = columns().filter(function (col) { return col.role.id !== UNASSIGNED && col.cards.length; });
  var height = CARD.top + 64 + rows.length * CARD.rowHeight + 250;
  var cover = tripPhoto(trip.destination, trip.startDate);
  var headPhoto = cover ? cover.src : '/img/photo/forest-hills.jpg';
  var srcs = [headPhoto].concat(rows.map(function (row) { return rolePhoto(row.role.title); }));
  return document.fonts.ready.then(function () { return Promise.all(srcs.map(loadImage)); }).then(function (imgs) {
    var canvas = document.createElement('canvas');
    canvas.width = CARD.width;
    canvas.height = height;
    var ctx = canvas.getContext('2d');
    ctx.fillStyle = IMAGE_COLORS.paper;
    ctx.fillRect(0, 0, CARD.width, height);

    drawCardHead(ctx, imgs[0]);
    drawCardRows(ctx, rows, imgs.slice(1));
    drawCardStamp(ctx);
    drawCardFoot(ctx, height);
    // 사진이 들어가 PNG 는 무겁다
    return new Promise(function (resolve) { canvas.toBlob(resolve, 'image/jpeg', 0.9); });
  });
}

// 머리: 여행지 사진 위에 방 이름
function drawCardHead(ctx, photo) {
  var width = CARD.width, pad = CARD.pad, top = CARD.top;
  drawCover(ctx, photo, 0, 0, width, top);
  drawPhotoShade(ctx, width, top, CARD.shade);

  ctx.fillStyle = '#ffffff';
  ctx.textAlign = 'left';
  ctx.font = '600 40px ' + CARD.font;
  ctx.fillText('우리 여행 역할 발표', pad, top - 170);
  fitText(ctx, trip.title, { left: pad, baseline: top - 82, maxWidth: width - pad * 2 - 200 },
    { weight: 800, size: 76, minSize: 48 });
  var period = trip.startDate ? formatPeriod(trip.startDate, trip.endDate) : null;
  var meta = [trip.destination, period, trip.members.length + '명'].filter(Boolean).join(' · ');
  ctx.font = '400 34px ' + CARD.font;
  ctx.fillStyle = 'rgba(255,255,255,0.86)';
  ctx.fillText(cutToWidth(ctx, meta, width - pad * 2 - 200), pad, top - 30);
}

// 역할마다 한 줄: 동그란 사진, 역할 이름, 사람, 첫 근거. 다 그린 뒤의 y 를 돌려준다
function drawCardRows(ctx, rows, photos) {
  var pad = CARD.pad, radius = CARD.photo / 2;
  var rowTop = CARD.top + 64;
  rows.forEach(function (row, i) {
    var cx = pad + radius, cy = rowTop + 70;
    ctx.save();
    ctx.beginPath();
    ctx.arc(cx, cy, radius, 0, Math.PI * 2);
    ctx.clip();
    drawCover(ctx, photos[i], cx - radius, cy - radius, CARD.photo, CARD.photo);
    ctx.restore();

    var tx = pad + CARD.photo + 36, maxW = CARD.width - tx - pad;
    ctx.fillStyle = CARD.muted;
    ctx.font = '600 32px ' + CARD.font;
    ctx.fillText(cutToWidth(ctx, row.role.title, maxW), tx, rowTop + 34);
    ctx.fillStyle = CARD.ink;
    var names = row.cards.map(function (card) { return card.member.name; }).join(' · ');
    fitText(ctx, names, { left: tx, baseline: rowTop + 96, maxWidth: maxW }, { weight: 800, size: 52, minSize: 34 });
    var reason = row.cards.map(function (card) { return card.reasons[0]; }).filter(Boolean)[0];
    if (reason) {
      ctx.fillStyle = CARD.accent;
      ctx.font = '600 30px ' + CARD.font;
      ctx.fillText(reason, tx, rowTop + 144, maxW);
    }
    if (i < rows.length - 1) {
      ctx.fillStyle = '#e3e6ea';
      ctx.fillRect(tx, rowTop + CARD.rowHeight - 12, CARD.width - tx - pad, 2);
    }
    rowTop += CARD.rowHeight;
  });
  return rowTop;
}

// 도장: 정해졌다는 맛. 머리 사진 오른쪽 아래 경계에 비스듬히
function drawCardStamp(ctx) {
  var red = 'rgba(220,53,69,0.9)';
  ctx.save();
  ctx.translate(CARD.width - CARD.pad - 96, CARD.top - 40);
  ctx.rotate(-0.21);
  ctx.fillStyle = 'rgba(245,246,248,0.94)';
  ctx.beginPath();
  ctx.arc(0, 0, 92, 0, Math.PI * 2);
  ctx.fill();
  ctx.strokeStyle = red;
  ctx.lineWidth = 8;
  ctx.beginPath();
  ctx.arc(0, 0, 80, 0, Math.PI * 2);
  ctx.stroke();
  ctx.fillStyle = red;
  ctx.textAlign = 'center';
  ctx.font = '800 50px ' + CARD.font;
  ctx.fillText('확정', 0, 18);
  ctx.restore();
}

// 바닥: 바꾸는 법과 주소
function drawCardFoot(ctx, height) {
  var pad = CARD.pad, maxW = CARD.width - pad * 2;
  ctx.textAlign = 'left';
  ctx.fillStyle = CARD.muted;
  ctx.font = '400 32px ' + CARD.font;
  ctx.fillText('바꾸고 싶으면 방에서 카드만 옮기면 돼요', pad, height - 170, maxW);
  ctx.fillStyle = CARD.ink;
  ctx.font = '800 44px ' + CARD.font;
  ctx.fillText('TripMate', pad, height - 96);
  ctx.fillStyle = CARD.muted;
  ctx.font = '400 32px ' + CARD.font;
  ctx.fillText('우리도 1분 만에 정해 보기 → ' + location.host, pad, height - 46, maxW);
}

// 그림과 같이 가는 글의 링크는 이 역할 보드 화면
function shareRoleCard() {
  var button = $('#btn-card').prop('disabled', true);
  drawRoleCard().then(function (blob) {
    var text = '[' + trip.title + '] 역할 나왔다 ㅋㅋ ' + location.origin + location.pathname;
    return shareImage(blob, 'tripmate-roles.jpg', text, '역할 카드를 저장했어요. 단톡방에 올려 주세요.');
  }).catch(function () { showToast('카드를 만들지 못했어요. 다시 눌러 주세요.'); })
    .finally(function () { button.prop('disabled', false); });
}

$(function () {
  $('#btn-recommend').click(askRecommend);
  $('#btn-card').text(shareLabel('결과 카드 공유하기', '결과 카드 저장하기')).click(shareRoleCard);
  $('#btn-copy').click(sendResult);
  $('#btn-travel').click(loadTravel);
  $('#role-form').on('submit', saveRole);
  $('#btn-role-delete').click(deleteRole);
  $('#btn-role-cancel').click(function () { closeDialog($('#role-editor')[0]); });
  $('#btn-picker-close').click(closePicker);
  bindDialogSwipe($('#role-picker'));
  bindDialogSwipe($('#role-editor'));
  // 창 바깥(어두운 곳)을 누르면 닫는다. 창 안을 누르면 target 이 안쪽 요소라 닫히지 않는다
  $('#role-picker').on('click', function (e) { if (e.target === this) closePicker(); })
    .on('close', function () { picking = null; });

  loadTrip(tripId).done(function (res) {
    trip = res;
    // 배정이 있으면 교통비도 바로 센다. "계산하기"를 찾아 누르지 않아도 보드 아래에 근거가 있다
    loadBoard().done(function () { if (board.assignments.length) loadTravel(); });
    listen(tripId, function (changed) {
      if (changed === 'trip') {
        // 방 규칙이면 "우리 규칙" 표시만 다시 그리고, 여행지가 바뀌었으면 길이 달라지니 교통비를 다시 센다
        loadTrip(tripId).done(function (t) {
          var moved = t.destination !== trip.destination;
          trip = t;
          if (moved && travel) loadTravelSoon();
          else renderTravel();
        });
      } else if (changed === 'members' || changed === 'all') {
        // 누가 들어오면 미배정 칸이 바뀌니 방 정보도 다시 읽는다
        loadTrip(tripId).done(function (t) { trip = t; loadBoard(); });
        if (travel) loadTravelSoon();
      } else if (changed === 'roles') {
        // 운전이 바뀌면 교통비도 바뀐다
        loadBoard();
        loadTravelSoon();
      } else if (changed === 'cars') {
        // 누가 차를 옮기면 차마다 1인 교통비가 바뀐다
        loadTravelSoon();
      } else if (changed === 'stays' && travel) {
        // 숙소를 정하면 도착지가 방 지역에서 숙소로 바뀐다
        loadTravelSoon();
      }
    });
  });
});
