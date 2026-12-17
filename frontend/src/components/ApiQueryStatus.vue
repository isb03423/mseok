<script>
import { ref } from 'vue';

// 같은 화면의 여러 조회가 동시에 진행될 때 회색 배경과 로딩 아이콘이 겹치지 않도록 활성 로더 순서를 공유합니다.
const activeLoaders = ref([]);
</script>

<script setup>
import { computed, watch } from 'vue';
import InlineFeedback from './InlineFeedback.vue';
import LoadingIcon from './LoadingIcon.vue';

// 로딩은 화면 중앙 모달 오버레이로, 실패 메시지는 본문 인라인 안내로 표시합니다.
const props = defineProps({
    pending: Boolean,
    error: { type: String, default: '' },
    label: { type: String, default: '불러오는 중' },
});
const emit = defineEmits(['retry']);

const loaderId = Symbol();

// 조회가 시작되면 활성 로더에 등록하고, 완료되거나 컴포넌트가 사라지면 즉시 해제합니다.
watch(
    () => props.pending,
    (isPending, _, onCleanup) => {
        if (!isPending) return;
        activeLoaders.value = [...activeLoaders.value, loaderId];
        onCleanup(() => {
            activeLoaders.value = activeLoaders.value.filter((id) => id !== loaderId);
        });
    },
    { immediate: true },
);

const showLoadingModal = computed(() => props.pending && activeLoaders.value[0] === loaderId);
</script>

<template>
    <div v-if="showLoadingModal" class="loading-modal" aria-busy="true">
        <div class="loading-modal__box">
            <LoadingIcon :label="label" :size="44" />
        </div>
    </div>
    <InlineFeedback v-else-if="!pending && error" :message="error">
        <button type="button" class="inline-feedback__retry" @click="emit('retry')">다시 시도</button>
    </InlineFeedback>
</template>
