const statusKeys = { NORMAL: 'normal', INSPECTING: 'inspection', STOPPED: 'stopped' }
const sampleStatusInterval = 20

// 공공데이터의 예시 상태는 시설 ID로 고정해 종합현황과 개별 현황에서 동일하게 표시합니다.
export function displayFacilityStatus(item) {
    if (item.operationalStatus !== 'UNKNOWN') return statusKeys[item.operationalStatus]
    // 고양시 거점의 시연 상태는 시설 ID에 따른 예시 배정에서 제외합니다.
    if (item.facilityName === '고양시 농업기술센터(거점소독시설)') return 'normal'
    const sampleSlot = item.facilityId % sampleStatusInterval
    if (sampleSlot === 0) return 'inspection'
    if (sampleSlot === 1) return 'stopped'
    return 'normal'
}

// 표와 지도에 사용하는 표시 상태를 집계해 상세 화면과 종합현황의 카드에 반영합니다.
export function countFacilityStatuses(facilities) {
    const totals = { normal: 0, inspection: 0, stopped: 0 }
    for (const { status } of facilities) {
        if (status) totals[status]++
    }
    return totals
}
