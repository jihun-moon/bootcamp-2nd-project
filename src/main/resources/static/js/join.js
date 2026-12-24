// 초대 링크로 들어오기. 로그인돼 있으면 바로 참여, 아니면 "이름만 쓰고 들어가기"(손님)와 카카오로 시작.
// 들어오면 할 일(설문)로 바로 간다
var inviteCode = encodeURIComponent($('body').data('invite-code'));

function enterTrip(res) {
  location.replace('/trips/' + res.tripId + '/survey');
}

function wrongLink(message) {
  $('#message').text(message || '초대 링크가 맞지 않아요. 방장에게 링크를 다시 받아 주세요.').prop('hidden', false);
  $('#guest-form').prop('hidden', true);
  $('#wrong-home').prop('hidden', false);
}

// 서버가 잠깐 안 될 때. 링크 탓이 아니니 링크를 다시 받으라고 하지 않는다
function tryLater() {
  $('#message').text('지금 연결이 안 돼요. 잠시 뒤 새로 고쳐 주세요.').prop('hidden', false);
}

function askName() {
  $('#message').prop('hidden', true);
  $('#guest-form').prop('hidden', false);
  $('#guest-name').trigger('focus');
}

// GET: /api/me  -> 401 이면 로그인 전(api() 를 쓰면 로그인 화면으로 가 버려서 $.ajax 로 직접 묻고 이름 칸을 연다)
// POST: /api/invites/3f9a1c2b7d4e  -> { "tripId": 1 }
function joinIfLoggedIn() {
  $.ajax({ url: '/api/me', type: 'GET' }).done(function () {
    api('POST', '/api/invites/' + inviteCode).done(enterTrip)
      .fail(function (xhr) {
        if (xhr.status === 404) wrongLink();
        else if (xhr.status === 403) wrongLink('방장이 이 방에서 뺐어요. 다시 들어가려면 방장에게 물어봐 주세요.');
        else tryLater();
      });
  }).fail(function (xhr) {
    if (xhr.status === 401) askName();
    else tryLater();
  });
}

// POST: /api/invites/3f9a1c2b7d4e/guest  { "name": "민재" }  -> { "tripId": 1 }   손님 계정이 생기고 로그인된다
function joinAsGuest(e) {
  e.preventDefault();
  var name = $('#guest-name').val().trim();
  if (!name) {
    $('#guest-name').trigger('focus');
    return;
  }
  var button = $(this).find('button[type="submit"]').prop('disabled', true);
  api('POST', '/api/invites/' + inviteCode + '/guest', { name: name }).done(enterTrip).fail(function (xhr) {
    button.prop('disabled', false);
    if (xhr.status === 404) wrongLink();
    else if (xhr.status === 429) $('#guest-error').text('지금은 이름만으로 들어갈 수 없어요. 카카오로 시작해 주세요.').prop('hidden', false);
    else if (xhr.status === 400) $('#guest-error').text('이름을 1~20자로 적어 주세요.').prop('hidden', false);
  });
}

$(function () {
  // 카카오로 시작하면 로그인 뒤 이 초대 화면으로 돌아와 바로 들어간다
  $('#guest-kakao').on('click', function () { rememberReturnPath(location.pathname); });
  $('#guest-form').on('submit', joinAsGuest);
  // 서버가 이미 없는 코드라고 알려 줬으면 이름 칸을 열지 않는다
  if ($('body').data('invite-found') === false) wrongLink();
  else joinIfLoggedIn();
});
