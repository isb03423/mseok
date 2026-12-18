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

// 도로명 주소가 있으면 우선 표시하고 없으면 지번 주소를 사용합니다.
export async function lookupMapAddress(point) {
    const maps = await loadKakaoMaps()
    if (!maps.services?.Geocoder) return null

    return new Promise((resolve) => {
        new maps.services.Geocoder().coord2Address(point.longitude, point.latitude, (results, status) => {
            if (status !== maps.services.Status.OK) {
                resolve(null)
                return
            }
            const address = results[0]
            resolve(address?.road_address?.address_name ?? address?.address?.address_name ?? null)
        })
    })
}
