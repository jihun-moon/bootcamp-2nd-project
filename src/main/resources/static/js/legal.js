// 개인정보처리방침 화면. 로그인한 사람에게만 탈퇴 단추를 보인다(로그인 안 했으면 /api/me 가 401, 로그인 화면으로 보내지 않는다)
$(function () {
  $.ajax({ url: '/api/me', type: 'GET' }).done(function () {
    $('#withdraw').prop('hidden', false);
  });
  $('#btn-withdraw').on('click', withdraw);
});

function withdraw() {
  var ask = '탈퇴할까요? 혼자 있던 방은 지워지고 같이 있던 방에서는 나가요. 되돌릴 수 없어요.';
  if (!window.confirm(ask)) return;
  api('DELETE', '/api/me').done(function () {
    showToast('탈퇴했어요. 그동안 고마웠어요.');
    setTimeout(function () { location.href = '/'; }, 1200);
  });
}
