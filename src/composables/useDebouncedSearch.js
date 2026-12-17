import { ref, watch } from 'vue'

// 입력이 잠시 멈췄을 때 검색하며, 화면을 떠나면 대기 중인 검색도 취소합니다.
export function useDebouncedSearch(query) {
  const keyword = ref(query.value)
  watch(query, (value, _previous, onCleanup) => {
    const timer = setTimeout(() => { keyword.value = value }, 250)
    onCleanup(() => clearTimeout(timer))
  })
  return keyword
}
