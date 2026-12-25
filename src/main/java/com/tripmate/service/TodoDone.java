package com.tripmate.service;

import com.tripmate.entity.Nudge;

// 할 일을 끝냈다는 알림. 콕(NudgeService)이 그 일로 받은 콕을 치운다. 이미 한 설문을 계속 하라고 하지 않게.
// memberId 가 null 이면 방 모두의 일이 끝난 것(숙소를 정하면 표를 더 받지 않는다)
public record TodoDone(Long tripId, Long memberId, Nudge.Kind kind) {
}
