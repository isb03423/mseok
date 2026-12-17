<script setup>
import { computed, onMounted, ref, toRaw, watch } from 'vue';
import { ElTable } from 'element-plus';

// 반복되는 업무 목록 표를 Element Plus ElTable 기반으로 통일하고, 단일 선택 상태는 currentRowKey 한 값으로 동기 제어합니다.
const props = defineProps({
    data: { type: Array, required: true },
    rowKey: { type: [String, Function], default: undefined },
    currentRowKey: { type: [String, Number], default: undefined },
    emptyText: { type: String, default: '데이터가 없습니다.' },
    height: { type: [String, Number], default: undefined },
    maxHeight: { type: [String, Number], default: undefined },
    clickable: { type: Boolean, default: false },
    rowClassName: { type: [String, Function], default: undefined },
    ariaLabel: { type: String, default: '' },
});

const emit = defineEmits(['row-click']);
const tableRef = ref(null);

// 외부에서 currentRowKey를 제어할 때는 ElTable 내부 currentRow와 중복 강조되지 않도록 동기 클래스로만 단일 선택을 표시합니다.
const useInternalCurrentRow = computed(() => props.clickable && props.currentRowKey === undefined);

function getRowId(row, index) {
    if (typeof props.rowKey === 'function') return props.rowKey(row);
    if (typeof props.rowKey === 'string') return row?.[props.rowKey];
    return index;
}

function isRowSelected(row, index) {
    const key = props.currentRowKey;
    return key !== undefined && key !== '' && key !== null && getRowId(row, index) === key;
}

// Element Plus가 프록시로 감싼 행 객체를 전달해도 원본 배열 인덱스를 정확히 찾아냅니다.
function resolveRowIndex(row) {
    const rawRow = toRaw(row);
    const exactIndex = props.data.findIndex((item) => toRaw(item) === rawRow);
    if (exactIndex !== -1) return exactIndex;
    if (props.rowKey !== undefined) {
        const targetKey = getRowId(rawRow, -1);
        return props.data.findIndex((item, index) => getRowId(toRaw(item), index) === targetKey);
    }
    return -1;
}

// currentRowKey나 rowClassName이 바뀌면 새 함수를 전달해 ElTableBody가 즉시 모든 행 클래스를 다시 계산하도록 보장합니다.
const resolvedRowClassName = computed(() => {
    const custom = props.rowClassName;
    // computed가 currentRowKey 변화를 추적하도록 미리 읽어 둡니다.
    const key = props.currentRowKey;
    return (context) => {
        const classes = [];
        if (key !== undefined && key !== '' && key !== null && getRowId(context.row, context.rowIndex) === key) {
            classes.push('is-selected');
        }
        if (typeof custom === 'function') {
            const extra = custom(context);
            if (extra) classes.push(extra);
        } else if (custom) {
            classes.push(custom);
        }
        return classes.join(' ');
    };
});

function clearHoverArtifacts() {
    const table = tableRef.value;
    table?.store?.commit?.('setHoverRow', null);
    const root = table?.$el;
    if (!root) return;
    root.querySelectorAll('tr.hover-row').forEach((row) => row.classList.remove('hover-row'));
    root.querySelectorAll('td.hover-cell').forEach((cell) => cell.classList.remove('hover-cell'));
}

// 클릭 가능한 그리드는 특정 셀 버튼 대신 행 전체(tr)에 키보드 포커스와 선택 상태를 일관되게 부여합니다.
function syncClickableRows() {
    const root = tableRef.value?.$el;
    if (!root) return;
    const rows = root.querySelectorAll('.el-table__body tbody tr.el-table__row');
    rows.forEach((rowElement, index) => {
        if (!props.clickable) {
            rowElement.removeAttribute('tabindex');
            rowElement.removeAttribute('aria-selected');
            rowElement.removeAttribute('data-row-key');
            return;
        }
        const item = props.data[index];
        const rowId = item !== undefined ? getRowId(item, index) : index;
        rowElement.setAttribute('tabindex', '0');
        rowElement.setAttribute('aria-selected', item !== undefined && isRowSelected(item, index) ? 'true' : 'false');
        rowElement.setAttribute('data-row-key', String(rowId));
    });
}

function handleRowClick(row, column, event) {
    // 행 안의 체크박스·전용 작업 버튼을 눌렀을 때는 해당 컨트롤만 동작하고 행 선택을 중복 실행하지 않습니다.
    if (props.clickable && event?.target?.closest?.('button, input, a, select, textarea, label')) return;
    emit('row-click', row, column, event, resolveRowIndex(row));
}

function handleTableKeydown(event) {
    if (!props.clickable || (event.key !== 'Enter' && event.key !== ' ')) return;
    const rowElement = event.target?.closest?.('tr.el-table__row');
    if (!rowElement || event.target !== rowElement) return;
    const rows = [...(tableRef.value?.$el?.querySelectorAll('.el-table__body tbody tr.el-table__row') ?? [])];
    const index = rows.indexOf(rowElement);
    if (index < 0 || index >= props.data.length) return;
    event.preventDefault();
    emit('row-click', props.data[index], null, event, index);
}

onMounted(syncClickableRows);

// 선택 행이나 데이터가 바뀔 때 이전 hover 잔상을 지우고 각 행의 키보드·선택 속성을 동기화합니다.
watch(
    [() => props.clickable, () => props.currentRowKey, () => props.data],
    () => {
        clearHoverArtifacts();
        syncClickableRows();
    },
    { flush: 'post' },
);

// 고정 헤더와 본문 스크롤 영역이 분리된 ElTable에서 지정 행이 보이도록 본문 스크롤을 맞춥니다.
function scrollToRow(index) {
    const root = tableRef.value?.$el;
    const body = root?.querySelector('.el-table__body-wrapper');
    const row = body?.querySelectorAll('tbody tr')?.[index];
    if (!body || !row) return;
    const wrap = body.querySelector('.el-scrollbar__wrap') ?? body;
    const top = row.getBoundingClientRect().top - wrap.getBoundingClientRect().top;
    if (top < 0 || top + row.clientHeight > wrap.clientHeight) {
        wrap.scrollTop = Math.max(0, wrap.scrollTop + top);
    }
}

// 상세 패널을 닫을 때 이전에 선택했던 행으로 키보드 포커스를 돌려줍니다.
function focusRowByKey(key) {
    const root = tableRef.value?.$el;
    if (!root || key === undefined || key === null || key === '') return;
    const target = [...root.querySelectorAll('.el-table__body tbody tr.el-table__row')].find(
        (rowElement) => rowElement.dataset.rowKey === String(key),
    );
    target?.focus();
}

function resetScroll() {
    const wrap = tableRef.value?.$el?.querySelector('.el-table__body-wrapper .el-scrollbar__wrap');
    if (wrap) wrap.scrollTop = 0;
}

// 부모 화면에는 행 스크롤과 포커스 제어에 필요한 동작만 공개합니다.
defineExpose({ scrollToRow, focusRowByKey, resetScroll });
</script>

<template>
    <ElTable
        ref="tableRef"
        :data="data"
        :row-key="rowKey"
        :highlight-current-row="useInternalCurrentRow"
        :empty-text="emptyText"
        :height="height"
        :max-height="maxHeight"
        :row-class-name="resolvedRowClassName"
        :aria-label="ariaLabel || undefined"
        class="app-data-table"
        :class="{ 'app-data-table--clickable': clickable }"
        @row-click="handleRowClick"
        @keydown="handleTableKeydown"
    >
        <slot />
    </ElTable>
</template>
