<script setup>
import { ElDialog } from 'element-plus';
import ApiQueryStatus from './ApiQueryStatus.vue';
import InlineFeedback from './InlineFeedback.vue';

// FE-06~08 기준에 맞춰 확인·경고 모달의 닫기 제어, 중복 클릭 방지, 오류 표시를 공통화합니다.
const props = defineProps({
    modelValue: { type: Boolean, required: true },
    title: { type: String, required: true },
    confirmText: { type: String, default: '확인' },
    confirmTone: { type: String, default: 'primary' },
    busy: { type: Boolean, default: false },
    dismissible: { type: Boolean, default: true },
    busyLabel: { type: String, default: '' },
    error: { type: String, default: '' },
});

const emit = defineEmits(['update:modelValue', 'confirm', 'cancel']);

// 필수 입력 모달이나 요청 처리 중에는 ESC와 바깥 클릭으로 창을 닫지 못하게 합니다.
function handleOpenChange(open) {
    if (!open && (props.busy || !props.dismissible)) return;
    emit('update:modelValue', open);
    if (!open) emit('cancel');
}

function close() {
    if (props.busy || !props.dismissible) return;
    emit('update:modelValue', false);
    emit('cancel');
}
</script>

<template>
    <ElDialog
        :model-value="modelValue"
        :title="title"
        class="app-confirm-dialog ops-confirm-dialog"
        align-center
        :close-on-click-modal="!busy && dismissible"
        :close-on-press-escape="!busy && dismissible"
        :show-close="!busy && dismissible"
        @update:model-value="handleOpenChange"
    >
        <slot />
        <InlineFeedback :message="error" />
        <ApiQueryStatus v-if="busyLabel" :pending="busy" :label="busyLabel" />
        <template #footer>
            <button v-if="dismissible" type="button" class="app-confirm-dialog__button" :disabled="busy" @click="close">
                취소
            </button>
            <button
                type="button"
                class="app-confirm-dialog__button"
                :class="confirmTone === 'danger' ? 'app-confirm-dialog__button--danger' : 'app-confirm-dialog__button--primary'"
                :disabled="busy"
                @click="emit('confirm')"
            >
                {{ confirmText }}
            </button>
        </template>
    </ElDialog>
</template>
