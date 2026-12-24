package com.tripmate.entity;

import jakarta.persistence.*;

import java.util.ArrayList;
import java.util.List;

// 한 사람은 역할 하나. 카드를 옮기면 새 행을 만들지 않고 role 만 바꿔서 version 이 이어지게 한다
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = "member_id"))
public class Assignment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Member member;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Role role;

    // 화면에 "왜 이 역할인지"를 보여 주려고 매칭 때 근거를 같이 남긴다. 손으로 옮기면 비운다
    @ElementCollection
    @CollectionTable(name = "assignment_reason")
    @OrderColumn(name = "position")
    @Column(name = "reason")
    private List<String> reasons = new ArrayList<>();

    // 두 사람이 같은 카드를 동시에 옮기면 늦게 온 쪽이 OptimisticLockException 으로 막힌다
    @Version
    private Long version;

    // 사람이 손으로 놓거나 옮긴 카드. 늦게 들어온 사람 때문에 다시 짤 때 이 뜻은 지우지 않는다.
    // null 은 추천이 놓은 것. 기존 행이 있는 DB 에 NOT NULL 열을 더하지 않으려고 boolean 대신 Boolean
    private Boolean byHand;

    protected Assignment() {
    }

    public Assignment(Member member, Role role, List<String> reasons) {
        this.member = member;
        this.role = role;
        this.reasons.addAll(reasons);
    }

    public static Assignment placedByHand(Member member, Role role) {
        var assignment = new Assignment(member, role, List.of());
        assignment.byHand = true;
        return assignment;
    }

    // 추천이 다시 앉힌다. 자리와 근거가 그대로면 건드리지 않아 화면이 들고 있는 version 도 그대로다
    public void recommend(Role role, List<String> reasons) {
        this.byHand = null;
        if (this.role == role && this.reasons.equals(reasons)) return;
        this.role = role;
        this.reasons.clear();
        this.reasons.addAll(reasons);
    }

    public void moveTo(Role role) {
        this.role = role;
        this.reasons.clear();
        this.byHand = true;
    }

    public Member getMember() { return member; }
    public Role getRole() { return role; }
    // 예전 추천은 이동이 불편한 사정을 "이동 적은 역할 우선"으로 저장했다. 본인과 방장만 볼 일이라 그 줄은 내주지 않는다
    // 예전 줄 끝의 점수("차 있음 +4")도 떼고 내준다
    public List<String> getReasons() {
        return reasons.stream()
                .filter(reason -> !reason.startsWith("이동 적은"))
                .map(reason -> reason.replaceAll(" [+-]\\d+$", ""))
                .toList();
    }
    public Long getVersion() { return version; }
    public boolean isByHand() { return Boolean.TRUE.equals(byHand); }
}
