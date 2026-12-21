// 개인정보처리방침 화면. 탈퇴 절은 누구에게나 보이고, 단추는 로그인한 사람에게만 뜬다
// (로그인 안 했으면 /api/me 가 401. api() 는 401 이면 로그인 화면으로 보내서 $.ajax 를 직접 쓴다)
$(function () {
  $.ajax({ url: '/api/me', type: 'GET' }).done(function () {
    $('#withdraw-login').prop('hidden', true);
    $('#btn-withdraw').prop('hidden', false);
  });
  $('#btn-withdraw').on('click', withdraw);
});

function withdraw() {
  var ask = '탈퇴할까요? 혼자 있던 방은 지워지고 같이 있던 방에서는 나가요. 되돌릴 수 없어요.';
  askConfirm(ask, '탈퇴하기', true).done(function () {
    api('DELETE', '/api/me').done(function () {
      showToast('탈퇴했어요. 그동안 고마웠어요.');
      setTimeout(function () { location.href = '/'; }, 1200);
    });
  });
}
