<script setup>
import loading from '../assets/images/session-loading.gif';
import loadingStill from '../assets/images/session-loading-still.png';

// 화면마다 읽어 줄 상태는 달라도 GIF와 움직임 줄이기 설정은 한곳에서 관리합니다.
defineProps({
    label: { type: String, default: '불러오는 중' },
    size: { type: Number, default: 36 },
});
</script>

<template>
    <span class="loading-icon inline-flex shrink-0" role="status" :aria-label="label">
        <picture>
            <source media="(prefers-reduced-motion: reduce)" :srcset="loadingStill" />
            <img :src="loading" alt="" :width="size" :height="size" class="block" />
        </picture>
    </span>
</template>
