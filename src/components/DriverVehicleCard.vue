<script setup>
// 카드 한 장에 표시할 차량 정보를 부모 화면에서 받습니다.
defineProps({ vehicle: { type: Object, required: true }, operationEnabled: Boolean, busy: Boolean });
// emit은 버튼 클릭을 부모에게 알립니다. 어떤 화면을 열지는 부모가 결정합니다.
defineEmits(['certificate', 'history', 'operation']);
</script>

<template>
    <article class="driver-vehicle">
        <div class="driver-vehicle__heading">
            <h3>{{ vehicle.plate }}</h3>
            <span class="driver-badge">{{ vehicle.status }}</span>
        </div>
        <p>{{ vehicle.type }}</p>
        <!-- 모의 API에서 받은 운행 상태를 보여주며 실제 API가 확정되면 같은 카드로 연결합니다. -->
        <p role="status">
            운행 상태: {{ operationEnabled ? (vehicle.running ? '운행 중' : '운행 대기') : 'API 연동 대기' }}
        </p>
        <button
            class="admin-auth__action driver-vehicle__operation"
            :disabled="busy || !operationEnabled"
            :title="operationEnabled ? undefined : '운행 상태 API 확정 후 이용할 수 있습니다.'"
            @click="$emit('operation')"
        >
            {{ vehicle.running ? '운행 종료' : '운행 시작' }}
        </button>
        <!-- 반복 렌더링에서 각 카드의 이벤트는 부모가 넘겨준 해당 차량과 함께 처리됩니다. -->
        <div class="driver-vehicle__actions">
            <button class="admin-auth__action admin-auth__action--secondary" @click="$emit('certificate')">
                소독필증 조회
            </button>
            <button class="admin-auth__action admin-auth__action--secondary" @click="$emit('history')">
                발급이력 확인
            </button>
        </div>
    </article>
</template>
