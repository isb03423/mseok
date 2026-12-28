package com.mobility.mseok.global.security;

/**
 * 사용자 역할. JWT의 role 클레임에 이름 그대로 저장되고, Spring Security에서는 ROLE_ 접두사가 붙은 권한이 된다. 예: @PreAuthorize("hasRole('HUB_ADMIN')")
 */
public enum UserRole {

    /** 운전자: 본인 차량과 본인 차량의 소독필증만 조회 */
    DRIVER,

    /** 거점 관리자: 담당 거점소독시설 범위 */
    HUB_ADMIN,

    /** 통합관제 관리자: 관할 범위 */
    CONTROL_ADMIN,

    /** 축산관계시설 관리자: 담당 축산관계시설 범위 */
    LIVESTOCK_ADMIN
}
