import { vi } from 'vitest'

// 외부 지도 요청 없이 화면이 SDK에 넘긴 경로와 마커 선택, 확대 동작을 확인합니다.
export function stubKakaoMaps() {
    class LatLng {
        constructor(latitude, longitude) {
            this.latitude = latitude
            this.longitude = longitude
        }

        equals(other) {
            return this.latitude === other.latitude && this.longitude === other.longitude
        }
    }

    class LatLngBounds {
        points = []
        extend(point) { this.points.push(point) }
        getSouthWest() { return this.points[0] }
        getNorthEast() { return this.points.at(-1) }
    }

    class Point {
        constructor(x, y) {
            this.x = x
            this.y = y
        }
    }

    class Map {
        constructor(canvas, { level }) {
            this.canvas = canvas
            this.setLevel(level)
        }

        getLevel() { return this.level }
        setLevel(level) {
            this.level = level
            this.canvas.dataset.level = level
            this.events?.get('zoom_changed')?.()
            this.events?.get('idle')?.()
        }

        setBounds() { this.setLevel(8) }
        setCenter() {}
        panTo() {}
        relayout() {}

        // 확대 한 단계마다 화면상 거리를 두 배로 계산해 묶음이 풀리는지 검증합니다.
        getProjection() {
            const scale = 420 * 2 ** (8 - this.level)
            return {
                containerPointFromCoords: ({ latitude, longitude }) => new Point(longitude * scale, -latitude * scale),
                coordsFromContainerPoint: ({ x, y }) => new LatLng(-y / scale, x / scale),
            }
        }
    }

    class CustomOverlay {
        constructor({ map, position, content }) {
            this.setPosition(position)
            this.content = content
            this.setMap(map)
        }

        setMap(map) {
            if (map) map.canvas.append(this.content)
            else this.content.remove()
        }

        setPosition(position) {
            this.position = position
            if (this.content) this.content.dataset.position = JSON.stringify(position)
        }
        getPosition() { return this.position }
        setZIndex() {}
    }

    class Polyline {
        path = []
        constructor({ strokeColor }) { this.color = strokeColor }
        setPath(path) { this.path = path }
        getPath() { return this.path }
        setMap(map) {
            if (this.map) {
                this.map.lines.delete(this)
                this.syncLines(this.map)
            }
            this.map = map
            if (map) {
                map.lines ??= new Set()
                map.lines.add(this)
                this.syncLines(map)
            }
        }

        syncLines(map) {
            const lines = [...map.lines]
            map.canvas.dataset.path = JSON.stringify(lines.flatMap((line) => line.path))
            map.canvas.dataset.paths = JSON.stringify(lines.map((line) => ({ color: line.color, points: line.path })))
        }
    }

    vi.stubGlobal('kakao', {
        maps: {
            LatLng, LatLngBounds, Map, CustomOverlay, Polyline, Point,
            event: {
                addListener(map, name, callback) {
                    map.events ??= new globalThis.Map()
                    map.events.set(name, callback)
                },
                removeListener(map, name) { map.events?.delete(name) },
            },
        },
    })
}
