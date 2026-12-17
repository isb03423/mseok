const clusterDistance = 36
const groupedOffsetLimit = 30
const expandedOffsetLimit = 72

// 가까운 후보부터 확인하고, 밀집 구역에서도 마커를 멀리 보내지 않습니다.
const offsets = []
for (let y = -expandedOffsetLimit; y <= expandedOffsetLimit; y += 6) {
    for (let x = -expandedOffsetLimit; x <= expandedOffsetLimit; x += 6) {
        const distance = Math.hypot(x, y)
        if (distance <= expandedOffsetLimit) offsets.push({ x, y, distance })
    }
}
offsets.sort((first, second) => first.distance - second.distance)

// 종류와 관계없이 가까운 시설을 하나로 묶고, 목록에서 선택한 시설은 개별로 표시합니다.
function groupFacilities(markers, selectedId) {
    const groups = []
    for (const marker of markers) {
        const group = marker.id !== selectedId && groups.find(({ first }) =>
            first.id !== selectedId && Math.abs(first.x - marker.x) < clusterDistance
            && Math.abs(first.y - marker.y) < clusterDistance,
        )
        if (group) group.members.push(marker)
        else groups.push({ first: marker, members: [marker] })
    }
    return groups.map(({ first, members }) => {
        if (members.length === 1) return first
        const count = members.length
        const middleX = members.reduce((sum, marker) => sum + marker.x, 0) / count
        const middleY = members.reduce((sum, marker) => sum + marker.y, 0) / count
        // 평균은 대표 시설을 고르는 데만 쓰고, 묶음은 실제 구성 시설 좌표에 둡니다.
        const anchors = members.map(({ x, y, position }) => ({ x, y, position })).sort((a, b) =>
            Math.hypot(a.x - middleX, a.y - middleY) - Math.hypot(b.x - middleX, b.y - middleY),
        )
        return {
            ...anchors[0],
            id: 'facility-group:' + first.id,
            anchors,
            memberIds: members.map(({ id }) => id),
            count,
            label: `방역시설 ${count}개소 묶음 확대`,
        }
    })
}

function footprint({ x, y, count }) {
    // 묶음의 핀 끝을 실제 좌표에 맞추고, 겹침 계산에는 오른쪽 위 숫자 배지도 포함합니다.
    if (count) return { left: x - 16, right: x + 28, top: y - 43, bottom: y + 3 }
    return { left: x - 14, right: x + 14, top: y - 14, bottom: y + 14 }
}

function overlap(first, second) {
    const width = Math.min(first.right, second.right) - Math.max(first.left, second.left)
    const height = Math.min(first.bottom, second.bottom) - Math.max(first.top, second.top)
    return Math.max(0, width) * Math.max(0, height)
}

function positionCost(area, occupied, viewport) {
    const covered = occupied.reduce((total, bounds) => total + overlap(area, bounds), 0)
    if (!viewport) return covered
    const outside = (area.right - area.left) * (area.bottom - area.top) - overlap(area, viewport)
    const underControls = viewport.controls ? overlap(area, viewport.controls) : 0
    return covered + outside * 2 + underControls * 2
}

export function layoutFacilityMarkers(markers, selectedId, group, viewport) {
    const displayed = group ? groupFacilities(markers, selectedId) : markers
    const selected = displayed.find(({ id }) => id === selectedId)
    const ordered = selected ? [selected, ...displayed.filter((marker) => marker !== selected)] : displayed
    const placed = new Map()
    const occupied = []
    const displaced = []

    // 먼저 겹치지 않는 마커의 위치를 확보해, 앞 마커의 이동이 뒤쪽 마커까지 밀어내는 일을 줄입니다.
    for (const marker of ordered) {
        const area = footprint(marker)
        const bounds = viewport && overlap(area, viewport) ? viewport : undefined
        if (positionCost(area, occupied, bounds) !== 0) {
            displaced.push({ marker, bounds })
            continue
        }
        placed.set(marker.id, marker)
        occupied.push(area)
    }

    const limit = group ? groupedOffsetLimit : expandedOffsetLimit
    for (const { marker, bounds } of displaced) {
        let best = marker
        let bestCost = positionCost(footprint(best), occupied, bounds)
        // 다른 시설 좌표로 겹침을 피할 수 있으면 실제 위치를 바꾸지 않는 표시 보정을 생략합니다.
        for (const anchor of marker.anchors ?? []) {
            if (bestCost === 0) break
            const candidate = { ...marker, ...anchor }
            const cost = positionCost(footprint(candidate), occupied, bounds)
            if (cost < bestCost) {
                best = candidate
                bestCost = cost
            }
        }

        const anchor = best
        for (const offset of offsets) {
            if (offset.distance > limit || bestCost === 0) break
            const candidate = { ...anchor, x: anchor.x + offset.x, y: anchor.y + offset.y, offset }
            const cost = positionCost(footprint(candidate), occupied, bounds)
            if (cost < bestCost) {
                best = candidate
                bestCost = cost
            }
        }
        placed.set(marker.id, best)
        occupied.push(footprint(best))
    }
    return ordered.map(({ id }) => placed.get(id))
}
