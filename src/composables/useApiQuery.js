import { ref, shallowRef, watch } from 'vue';
import { apiMessage } from '../api/client.js';

export function useApiQuery(source, load) {
    const data = shallowRef(null);
    const pending = ref(false);
    const error = ref('');
    const attempt = ref(0);
    let refreshCurrent;

    // 조회 조건이 바뀌거나 화면이 닫히면 이전 요청을 취소해 늦게 도착한 값이 덮어쓰지 못하게 합니다.
    watch(
        [source, attempt],
        ([params], _previous, onCleanup) => {
            const controller = new AbortController();
            onCleanup(() => controller.abort());
            data.value = null;
            pending.value = Boolean(params);
            error.value = '';
            refreshCurrent = params ? fetchData : undefined;
            if (!params) return;
            let loading = false;
            let refreshQueued = false;

            // 화면을 유지하며 다시 조회합니다. 조회 중 여러 갱신 요청이 오면 끝난 뒤 한 번만 더 조회합니다.
            async function fetchData() {
                if (controller.signal.aborted) return;
                if (loading) {
                    refreshQueued = true;
                    return;
                }
                loading = true;
                try {
                    const result = await load(params, controller.signal);
                    if (controller.signal.aborted) return;
                    data.value = result;
                    error.value = '';
                } catch (failure) {
                    if (!controller.signal.aborted) error.value = apiMessage(failure, '정보를 불러오지 못했습니다.');
                } finally {
                    loading = false;
                    if (!controller.signal.aborted) {
                        pending.value = false;
                        if (refreshQueued) {
                            refreshQueued = false;
                            fetchData();
                        }
                    }
                }
            }

            fetchData();
        },
        { immediate: true },
    );

    return {
        data,
        pending,
        error,
        refresh: () => refreshCurrent?.(),
        retry: () => {
            attempt.value += 1;
        },
    };
}
