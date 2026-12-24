// 체험 방: 탭만 바꾸고, 바꾸는 동작(카드 옮기기·투표)은 막고 실제 방을 만들라고 안내한다
function showTab(name) {
  $('.tab').each(function () {
    var on = this.dataset.tab === name;
    $(this).toggleClass('active', on).attr('aria-selected', on);
  });
  $('[data-panel]').each(function () { this.hidden = this.dataset.panel !== name; });
  window.scrollTo(0, 0);
}

$(function () {
  $('.tab').on('click', function () {
    var name = this.dataset.tab;
    smoothly(function () { showTab(name); });
  });
  $('[data-goto]').on('click', function (e) {
    e.preventDefault();
    var name = this.dataset.goto;
    smoothly(function () { showTab(name); });
  });
  // 접어 둔 줄 펼치기(실제 방의 "펼쳐 보기"·"3명 더 보기")
  $('[data-demo-more]').on('click', function () {
    $(this).closest('li').siblings().prop('hidden', false);
    $(this).closest('li').remove();
  });
  $('.member-card, [data-demo-action]').on('click', function () {
    showToast('체험 방이라 바뀌지 않아요. 내 여행방을 만들면 바로 쓸 수 있어요.');
  });
});
