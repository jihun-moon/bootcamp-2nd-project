// 로그인: 카카오 하나. 로그인 뒤 돌아갈 곳(next)을 맡겨 두고 카카오로 간다
var next = safeReturnPath(new URLSearchParams(location.search).get('next'));

$(function () {
  // GET: /api/auth/options  -> { "kakao": true }  키가 없는 서버면 단추 대신 안내를 보인다
  api('GET', '/api/auth/options').done(function (options) {
    $('#btn-kakao').prop('hidden', !options.kakao);
    $('#kakao-off').prop('hidden', options.kakao);
  }).fail(function () { showToast('지금 연결이 안 돼요. 잠시 뒤 새로 고쳐 주세요.'); });

  // 카카오에서 취소하고 돌아온 화면(/login?error)이면 처음에 맡겨 둔 곳(초대·방)을 그대로 둔다
  $('#btn-kakao').click(function () { if (location.search !== '?error') rememberReturnPath(next); });
});
