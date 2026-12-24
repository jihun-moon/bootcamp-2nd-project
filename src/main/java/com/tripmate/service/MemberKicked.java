package com.tripmate.service;

// 방장이 사람을 뺐을 때. 그 사람이 이미 받아 둔 정산 링크로 방 돈을 계속 보지 못하게 SettleService 가 옛 링크를 지운다
public record MemberKicked(Long tripId) {
}
