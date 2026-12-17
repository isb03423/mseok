<script setup>
import { CircleAlert } from 'lucide-vue-next';

// 수정할 입력이나 재시도할 콘텐츠 옆에 오류를 표시하고, 추가 조작은 부모가 전달합니다.
defineProps({
    message: { type: String, default: '' },
});
</script>

<template>
    <div v-if="message" class="inline-feedback flex flex-wrap items-center gap-2">
        <CircleAlert :size="16" class="shrink-0" aria-hidden="true" />
        <span role="alert">{{ message }}</span>
        <slot />
    </div>
</template>
