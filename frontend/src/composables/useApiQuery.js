import { ref, shallowRef, watch } from 'vue';
import { apiMessage } from '../api/client.js';

export function useApiQuery(source, load) {
    const data = shallowRef(null);
    const pending = ref(false);
    const error = ref('');
    const attempt = ref(0);

    // 조회 조건이 바뀌거나 화면이 닫히면 이전 요청을 취소해 늦게 도착한 값이 덮어쓰지 못하게 합니다.
    watch(
        [source, attempt],
        async ([params], _previous, onCleanup) => {
            const controller = new AbortController();
            onCleanup(() => controller.abort());
            data.value = null;
            pending.value = Boolean(params);
            error.value = '';
            if (!params) return;
            try {
                const result = await load(params, controller.signal);
                if (!controller.signal.aborted) data.value = result;
            } catch (failure) {
                if (!controller.signal.aborted) error.value = apiMessage(failure, '정보를 불러오지 못했습니다.');
            } finally {
                if (!controller.signal.aborted) pending.value = false;
            }
        },
        { immediate: true },
    );

    return {
        data,
        pending,
        error,
        retry: () => {
            attempt.value += 1;
        },
    };
}
