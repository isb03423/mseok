<script setup>
import { computed } from 'vue';
import { ChevronsLeft, ChevronsRight } from 'lucide-vue-next';

// 모든 목록 화면에서 첫 페이지(<<), 가운데 최대 5개 페이지 번호, 마지막 페이지(>>) 구조를 통일합니다.
const props = defineProps({
    currentPage: { type: Number, required: true },
    pageCount: { type: Number, required: true },
    disabled: { type: Boolean, default: false },
    label: { type: String, default: '목록 페이지' },
    alwaysShow: { type: Boolean, default: false },
});

const emit = defineEmits(['update:currentPage', 'change']);

const total = computed(() => Math.max(1, props.pageCount));
const current = computed(() => Math.min(Math.max(1, props.currentPage), total.value));

// 현재 페이지를 가운데에 두고 최대 5개의 연속 페이지 번호를 계산합니다.
const pages = computed(() => {
    const count = Math.min(5, total.value);
    const start = Math.max(1, Math.min(current.value - 2, total.value - count + 1));
    return Array.from({ length: count }, (_, index) => start + index);
});

function goTo(nextPage) {
    const target = Math.min(Math.max(1, nextPage), total.value);
    if (props.disabled || target === current.value) return;
    emit('update:currentPage', target);
    emit('change', target);
}
</script>

<template>
    <nav v-if="alwaysShow || total > 1" class="app-pagination" :aria-label="label">
        <button
            type="button"
            class="app-pagination__button"
            aria-label="첫 페이지"
            :disabled="disabled || current <= 1"
            @click="goTo(1)"
        >
            <ChevronsLeft aria-hidden="true" />
        </button>
        <button
            v-for="number in pages"
            :key="number"
            type="button"
            class="app-pagination__button"
            :class="{ 'is-active': number === current }"
            :aria-current="number === current ? 'page' : undefined"
            :disabled="disabled"
            @click="goTo(number)"
        >
            {{ number }}
        </button>
        <button
            type="button"
            class="app-pagination__button"
            aria-label="마지막 페이지"
            :disabled="disabled || current >= total"
            @click="goTo(total)"
        >
            <ChevronsRight aria-hidden="true" />
        </button>
    </nav>
</template>
