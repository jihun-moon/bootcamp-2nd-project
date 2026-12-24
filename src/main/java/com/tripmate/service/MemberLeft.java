package com.tripmate.service;

// 나감 표시가 끝난 뒤 알린다. 남은 사람으로 다시 셀 일(예: 나간 총무 자리를 남은 사람으로 채우기)이 듣는다
public record MemberLeft(Long tripId) {
}
