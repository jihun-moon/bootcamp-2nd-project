// 카카오 로그인 뒤 돌아갈 곳. 카카오로 떠나기 전에 rememberReturnPath()(common.js) 로 맡겨 둔 곳으로 간다
var next = null;
try {
  next = sessionStorage.getItem(RETURN_KEY);
  sessionStorage.removeItem(RETURN_KEY);
} catch (e) { /* 저장소가 막힌 창이면 첫 화면으로 */ }
location.replace(safeReturnPath(next));
