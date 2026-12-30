package com.tripmate.service;

import com.tripmate.entity.Member;

// 같은 사람의 두 자리를 합치기 직전. copy 는 비울 자리, original 은 남는 자리
public record MembersMerging(Long tripId, Member copy, Member original) {
}
