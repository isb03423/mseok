import { computed, ref, watch } from 'vue'
import { apiMessage } from '../api/client.js'
import { useApiQuery } from './useApiQuery.js'

// 기존 목록 끝에 도달하면 다음 API 페이지를 이어 붙입니다.
export function useScrollQuery(source, load, size = 20) {
  const first = useApiQuery(source, (params, signal) => load({ ...params, page: 0, size }, signal))
  const more = ref([])
  const page = ref(1)
  const nextPending = ref(false)
  const nextError = ref('')
  const end = ref(null)
  let controller

  watch(first.data, (_data, _previous, onCleanup) => {
    more.value = []
    page.value = 1
    nextPending.value = false
    nextError.value = ''
    onCleanup(() => controller?.abort())
  }, { flush: 'sync' })

  async function loadNext() {
    if (nextPending.value || page.value >= (first.data.value?.pageInfo.totalPages ?? 0)) return
    const request = new AbortController()
    controller = request
    nextPending.value = true
    nextError.value = ''
    try {
      const result = await load({ ...source(), page: page.value, size }, request.signal)
      if (!request.signal.aborted) {
        more.value = [...more.value, ...result.items]
        page.value += 1
      }
    } catch (error) {
      if (!request.signal.aborted) nextError.value = apiMessage(error, '이어서 불러오지 못했습니다.')
    } finally {
      if (!request.signal.aborted) nextPending.value = false
    }
  }

  watch([end, page, first.data], ([element], _previous, onCleanup) => {
    if (!element || !first.data.value || typeof IntersectionObserver === 'undefined') return
    const observer = new IntersectionObserver(([entry]) => {
      if (entry.isIntersecting && !nextError.value) loadNext()
    })
    observer.observe(element)
    onCleanup(() => observer.disconnect())
  }, { flush: 'post' })

  const data = computed(() => first.data.value && ({ ...first.data.value, items: [...first.data.value.items, ...more.value] }))
  // 첫 조회 이후 스크롤로 추가 요청할 때도 결과 표에서 로딩을 표시할 수 있게 합니다.
  return { ...first, data, end, nextPending, nextError, loadNext };
}
