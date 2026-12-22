<script setup>
import { House, MapPin, Scan, Warehouse } from 'lucide-vue-next'
import { computed, h, onBeforeUnmount, onMounted, ref, render, watch } from 'vue'
import { layoutFacilityMarkers } from '../utils/facilityMarkerLayout.js'
import { loadKakaoMaps, mapCoordinate } from '../utils/kakaoMaps.js'

const props = defineProps({
    label: { type: String, required: true },
    markers: { type: Array, default: () => [] },
    paths: { type: Array, default: () => [] },
    selectedId: { type: [Number, String], default: null },
    interactive: { type: Boolean, default: false },
    facilityMarkers: { type: Boolean, default: false },
})
const emit = defineEmits(['select'])

const canvas = ref(null)
const fitButton = ref(null)
const zoomControls = ref(null)
const loading = ref(true)
const error = ref('')
const initialLevel = 13
const minimumLevel = 1
const level = ref(initialLevel)
const fittedLevel = ref(initialLevel)
// 화면에 맞춘 줌을 100%로 두고 카카오맵의 한 단계당 두 배 확대 비율을 표시합니다.
const percentFormat = new Intl.NumberFormat('ko-KR', { style: 'percent', maximumFractionDigits: 2 })
const zoomPercent = computed(() => percentFormat.format(2 ** (fittedLevel.value - level.value)))
const overlays = new Map()
let sdk
let map
let lines = []
let resizeObserver
let fittedMarkers
let fittedPaths

function toLatLng({ latitude, longitude }) {
    return new sdk.LatLng(latitude, longitude)
}

// 지도 표시용 묶음이 움직여도 화면 맞춤과 선택에는 시설의 원본 좌표를 사용합니다.
const validMarkers = computed(() => props.markers.flatMap((marker) => {
    const point = mapCoordinate(marker)
    return point ? [{ ...marker, ...point }] : []
}))

function mapMarkers() {
    const markers = validMarkers.value.map((marker) => ({ ...marker, position: toLatLng(marker) }))
    if (!props.facilityMarkers) return markers
    const projection = map.getProjection()
    const projected = markers.map((marker) => {
        const { x, y } = projection.containerPointFromCoords(marker.position)
        return { ...marker, x, y }
    })
    // 줌 버튼과 지도 가장자리도 계산에 넣어 핀이 가려지는 일을 줄입니다.
    const controls = zoomControls.value
    const viewport = canvas.value?.clientWidth && {
        left: 0, top: 0, right: canvas.value.clientWidth, bottom: canvas.value.clientHeight,
        controls: controls && {
            left: controls.offsetLeft, top: controls.offsetTop,
            right: controls.offsetLeft + controls.offsetWidth, bottom: controls.offsetTop + controls.offsetHeight,
        },
    }
    return layoutFacilityMarkers(projected, props.selectedId, map.getLevel() > minimumLevel, viewport)
}

function selectMarker(marker, content) {
    if (!marker.count) {
        emit('select', marker.id)
        return
    }
    // 묶음을 누르면 그 위치를 중심으로 확대하고 사라진 버튼의 키보드 초점을 이어 줍니다.
    const restoreFocus = document.activeElement === content
    map.setLevel(Math.max(minimumLevel, map.getLevel() - 1))
    map.setCenter(marker.position)
    syncMarkers()
    if (restoreFocus && !content.isConnected) {
        const next = marker.memberIds.map((id) => overlays.get(id)?.content).find((item) => item?.tagName === 'BUTTON')
        const focusTarget = next ?? fitButton.value
        focusTarget?.focus()
    }
}

// 같은 항목은 SDK 객체를 재사용해서 GPS 갱신 때 마커와 지도 위치가 깜빡이지 않게 합니다.
function syncMarkers() {
    if (!map) return
    const markerIds = new Set()
    for (const marker of mapMarkers()) {
        markerIds.add(marker.id)

        let entry = overlays.get(marker.id)
        const selectable = props.interactive && marker.selectable !== false && !marker.count
        const clickable = selectable || Boolean(marker.count)
        if (!entry) {
            const content = document.createElement(clickable ? 'button' : 'span')
            content.className = 'kakao-map__marker'
            if (clickable) {
                content.type = 'button'
                content.addEventListener('click', () => selectMarker(entry.marker, content))
            }
            // 묶음은 숫자 핀으로, 개별 시설은 기존 집·창고 아이콘으로 표시합니다.
            if (marker.count) {
                content.classList.add('kakao-map__marker--group')
                render(h(MapPin, { size: 38, strokeWidth: 1.8, 'aria-hidden': 'true' }), content)
            } else if (props.facilityMarkers) {
                content.classList.add('kakao-map__marker--facility')
                const icon = marker.tone === 'checkpoint' ? Warehouse : House
                render(h(icon, { size: 15, strokeWidth: 2.4, 'aria-hidden': 'true' }), content)
            }
            const text = document.createElement('span')
            text.className = marker.count ? 'kakao-map__marker-count' : 'kakao-map__marker-text'
            text.setAttribute('aria-hidden', 'true')
            content.append(text)
            const overlay = new sdk.CustomOverlay({
                map, position: marker.position, content, clickable,
                yAnchor: marker.count ? 0.92 : props.facilityMarkers ? 0.5 : 1,
            })
            entry = { overlay, content, text }
            overlays.set(marker.id, entry)
        }

        entry.marker = marker
        const selected = marker.id === props.selectedId
        entry.content.dataset.tone = marker.tone ?? 'blue'
        if (props.facilityMarkers) {
            entry.content.dataset.status = marker.status ?? ''
        }
        // 좌표가 같은 시설이나 이동 경로 이벤트의 표시 위치만 조정합니다.
        const offset = marker.offset
        entry.content.classList.toggle('kakao-map__marker--offset', Boolean(offset))
        if (offset) {
            entry.content.style.setProperty('--marker-offset-x', `${offset.x}px`)
            entry.content.style.setProperty('--marker-offset-y', `${offset.y}px`)
        }
        entry.content.title = marker.title ?? marker.label
        entry.content.setAttribute('aria-label', marker.label)
        entry.text.textContent = marker.count ?? marker.text ?? ''
        entry.text.hidden = !marker.count && !marker.text
        if (selectable) entry.content.setAttribute('aria-pressed', String(selected))
        entry.overlay.setPosition(marker.position)
        entry.overlay.setZIndex(selected ? 5 : marker.count ? 2 : 1)
    }

    for (const [id, entry] of overlays) {
        if (markerIds.has(id)) continue
        removeMarker(entry)
        overlays.delete(id)
    }
}

function removeMarker({ overlay, content }) {
    // 카카오맵 오버레이를 내릴 때 연결된 Vue 아이콘도 정리합니다.
    if (props.facilityMarkers) render(null, content)
    overlay.setMap(null)
}

// 새 검색 결과나 운행 경로는 화면에 맞추고, 좌표만 갱신되면 사용자가 보고 있던 범위를 유지합니다.
function syncMap() {
    if (!map) return
    const markerIds = validMarkers.value.map(({ id }) => id).sort().join(',')
    const pathsChanged = fittedPaths !== props.paths
    if (pathsChanged) {
        lines.forEach((line) => line.setMap(null))
        lines = props.paths.map(({ points, color }) => {
            const path = points.map(mapCoordinate).filter(Boolean).map(toLatLng)
            const line = new sdk.Polyline({ strokeWeight: 5, strokeColor: color, strokeOpacity: 0.9 })
            line.setPath(path)
            line.setMap(path.length > 1 ? map : null)
            return line
        })
    }
    if (pathsChanged || fittedMarkers !== markerIds) {
        fittedMarkers = markerIds
        fittedPaths = props.paths
        fitMap()
    } else {
        syncMarkers()
    }
}

function fitMap() {
    // 패널 크기를 반영한 다음 현재 필터의 마커와 경로 전체를 화면에 맞춥니다.
    map.relayout()
    const positions = validMarkers.value.map(toLatLng)
    const points = [...lines.flatMap((line) => line.getPath()), ...positions]
    if (!points.length) {
        map.setCenter(new sdk.LatLng(36.4, 127.8))
        map.setLevel(initialLevel)
    } else {
        const bounds = new sdk.LatLngBounds()
        points.forEach((point) => bounds.extend(point))
        if (bounds.getSouthWest().equals(bounds.getNorthEast())) {
            // 먼저 배율을 바꾼 뒤 한 좌표로 맞춰, 확대 계산이 중심을 덮어쓰지 않게 합니다.
            map.setLevel(5)
            map.setCenter(points[0])
        } else {
            // 최대 축소에서도 남북 끝점이 한쪽으로 밀리지 않게 위아래 여백을 맞춥니다.
            map.setBounds(bounds, 48, 38, 48, 38)
        }
    }
    updateLevel()
    fittedLevel.value = level.value
    syncMarkers()
}

function updateLevel() {
    level.value = map.getLevel()
}

async function initialize() {
    error.value = ''
    loading.value = true
    try {
        sdk = await loadKakaoMaps()
        if (!canvas.value) return
        map = new sdk.Map(canvas.value, {
            center: new sdk.LatLng(36.4, 127.8),
            level: level.value,
            keyboardShortcuts: true,
            // 휠도 버튼과 같은 SDK 배율을 사용하므로 현재 배율 표시에 함께 반영됩니다.
            scrollwheel: true,
        })
        sdk.event.addListener(map, 'zoom_changed', updateLevel)
        // 확대나 이동이 끝나면 좌표를 화면 픽셀로 다시 계산해 묶음을 갱신합니다.
        if (props.facilityMarkers) sdk.event.addListener(map, 'idle', syncMarkers)
        syncMap()
        // 관제 지도를 크게 열거나 좁은 화면으로 전환해도 같은 중심을 유지합니다.
        if (typeof ResizeObserver !== 'undefined') {
            resizeObserver = new ResizeObserver(() => {
                map?.relayout()
                if (props.facilityMarkers) syncMarkers()
            })
            resizeObserver.observe(canvas.value)
        }
    } catch (failure) {
        disposeMap()
        error.value = failure.message || '지도를 초기화하지 못했습니다.'
    } finally {
        loading.value = false
    }
}

watch(() => [props.markers, props.paths, props.selectedId], syncMap, { flush: 'post' })
// 로딩이 끝난 직후 줌 버튼의 실제 영역을 적용합니다.
watch(zoomControls, () => {
    if (props.facilityMarkers && zoomControls.value) syncMarkers()
}, { flush: 'post' })
watch(() => props.selectedId, (id) => {
    const entry = overlays.get(id)
    if (entry && map) map.panTo(entry.overlay.getPosition())
}, { flush: 'post' })
function disposeMap() {
    resizeObserver?.disconnect()
    for (const entry of overlays.values()) removeMarker(entry)
    overlays.clear()
    lines.forEach((line) => line.setMap(null))
    lines = []
    if (map) {
        sdk.event.removeListener(map, 'zoom_changed', updateLevel)
        if (props.facilityMarkers) sdk.event.removeListener(map, 'idle', syncMarkers)
    }
    map = null
    fittedMarkers = undefined
    fittedPaths = undefined
    canvas.value?.replaceChildren()
}

onMounted(initialize)
onBeforeUnmount(disposeMap)
</script>

<template>
    <div class="kakao-map" role="region" :aria-label="label" :aria-busy="loading">
        <div ref="canvas" class="kakao-map__canvas"></div>
        <!-- 지도 연결이 실패하면 호출 화면이 제공한 분포 개요를 같은 카드에서 표시할 수 있습니다. -->
        <slot v-if="error && $slots.fallback" name="fallback" :retry="initialize" />
        <div v-else-if="loading || error" class="kakao-map__feedback" role="status">
            <p>{{ error || '지도를 불러오는 중입니다.' }}</p>
            <button v-if="error" type="button" class="gps-panel__button" @click="initialize">다시 시도</button>
        </div>
        <div v-else ref="zoomControls" class="kakao-map__zoom" role="group" aria-label="지도 배율">
            <button type="button" aria-label="지도 축소" :disabled="level >= 14" @click="map.setLevel(level + 1)">
                −
            </button>
            <button
                ref="fitButton"
                type="button"
                class="kakao-map__fit"
                :aria-label="`지도 화면 맞춤, 현재 배율 ${zoomPercent}`"
                title="지도 화면 맞춤"
                @click="fitMap"
            >
                <Scan :size="14" aria-hidden="true" />
                {{ zoomPercent }}
            </button>
            <button type="button" aria-label="지도 확대" :disabled="level <= minimumLevel" @click="map.setLevel(level - 1)">
                +
            </button>
        </div>
    </div>
</template>
