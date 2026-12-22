let sdkPromise

// 화면을 이동해도 같은 SDK 요청을 공유합니다. 요청이 실패하면 다음 시도에서 다시 불러옵니다.
export function loadKakaoMaps() {
    if (window.kakao?.maps?.Map) return Promise.resolve(window.kakao.maps)
    if (sdkPromise) return sdkPromise

    const key = import.meta.env.VITE_KAKAO_MAP_APP_KEY?.trim()
    if (!key) return Promise.reject(new Error('카카오맵 JavaScript 키가 설정되지 않았습니다.'))

    sdkPromise = new Promise((resolve, reject) => {
        const script = document.createElement('script')
        const params = new URLSearchParams({ appkey: key, autoload: 'false', libraries: 'services' })
        script.src = 'https://dapi.kakao.com/v2/maps/sdk.js?' + params
        script.async = true

        const fail = () => {
            clearTimeout(timeout)
            script.remove()
            reject(new Error('카카오맵을 불러오지 못했습니다. 연결 상태와 등록된 도메인을 확인해 주세요.'))
        }
        const timeout = setTimeout(fail, 12000)
        script.onerror = fail
        script.onload = () => {
            if (!window.kakao?.maps?.load) {
                fail()
                return
            }
            window.kakao.maps.load(() => {
                if (!window.kakao.maps.Map) {
                    fail()
                    return
                }
                clearTimeout(timeout)
                resolve(window.kakao.maps)
            })
        }
        document.head.append(script)
    }).catch((error) => {
        sdkPromise = undefined
        throw error
    })
    return sdkPromise
}

// API가 숫자나 숫자 문자열로 보낸 좌표를 받아 지도 SDK에 전달할 수 있는 범위인지 확인합니다.
export function mapCoordinate(point) {
    if (point?.latitude == null || point?.longitude == null) return null
    if (point.latitude === '' || point.longitude === '') return null

    const latitude = Number(point.latitude)
    const longitude = Number(point.longitude)
    if (!Number.isFinite(latitude) || !Number.isFinite(longitude)) return null
    if (Math.abs(latitude) > 90 || Math.abs(longitude) > 180) return null
    return { latitude, longitude }
}

const addressCache = new Map()
const addressRequests = new Map()

export function coordinateKey(point) {
    const valid = mapCoordinate(point)
    return valid ? `${valid.latitude.toFixed(6)},${valid.longitude.toFixed(6)}` : ''
}

export function formatCoordinateText(point) {
    const valid = mapCoordinate(point)
    return valid ? `${valid.latitude.toFixed(5)}, ${valid.longitude.toFixed(5)}` : ''
}

export function getCachedAddress(point) {
    const key = coordinateKey(point)
    return key ? (addressCache.get(key) ?? '') : ''
}

// 카카오맵 services 라이브러리의 Geocoder로 위도·경도를 주소로 변환하고 동일 좌표는 캐시합니다.
export async function resolveCoordinateAddress(point) {
    const valid = mapCoordinate(point)
    if (!valid) return null
    const key = `${valid.latitude.toFixed(6)},${valid.longitude.toFixed(6)}`
    if (addressCache.has(key)) return addressCache.get(key)
    if (addressRequests.has(key)) return addressRequests.get(key)

    const request = (async () => {
        const sdk = await loadKakaoMaps()
        const Geocoder = sdk.services?.Geocoder
        const okStatus = sdk.services?.Status?.OK
        if (!Geocoder || !okStatus) return null
        const geocoder = new Geocoder()
        const address = await new Promise((resolve) => {
            geocoder.coord2Address(valid.longitude, valid.latitude, (result, status) => {
                if (status === okStatus && result?.[0]) {
                    resolve(result[0].road_address?.address_name || result[0].address?.address_name || null)
                    return
                }
                if (typeof geocoder.coord2RegionCode === 'function') {
                    geocoder.coord2RegionCode(valid.longitude, valid.latitude, (regions, regionStatus) => {
                        const region =
                            regionStatus === okStatus
                                ? (regions?.find((item) => item.region_type === 'H') ?? regions?.[0])
                                : null
                        resolve(region?.address_name || null)
                    })
                    return
                }
                resolve(null)
            })
        })
        if (address) addressCache.set(key, address)
        return address
    })()
        .catch(() => null)
        .finally(() => {
            addressRequests.delete(key)
        })

    addressRequests.set(key, request)
    return request
}
