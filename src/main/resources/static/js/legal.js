// 개인정보처리방침 화면. 탈퇴 절은 누구에게나 보이고, 단추는 로그인한 사람에게만 뜬다
$(function () {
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
