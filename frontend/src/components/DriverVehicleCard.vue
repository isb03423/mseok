<script setup>
import { computed } from 'vue';

// 차량의 현재 운행 상태와 등록 상태에 따라 같은 조작 버튼을 활성화합니다.
const props = defineProps({ vehicle: { type: Object, required: true }, busy: Boolean, gpsStatus: String });
const operationEnabled = computed(() => typeof props.vehicle.running === 'boolean' && props.vehicle.operationEnabled !== false);
// emit은 버튼 클릭을 부모에게 알립니다. 어떤 작업을 할지는 부모가 결정합니다.
defineEmits(['operation', 'track', 'select-destination']);
</script>

<template>
    <article class="driver-vehicle">
        <div class="driver-vehicle__heading">
            <h3>{{ vehicle.plate }}</h3>
            <span class="driver-badge">{{ vehicle.status }}</span>
        </div>
        <p>{{ vehicle.type }}</p>
        <!-- API 연결 상태와 등록 상태는 운행 버튼의 사용 가능 여부에 반영합니다. -->
        <p role="status">
            운행 상태: {{ typeof vehicle.running === 'boolean' ? (vehicle.running ? '운행 중' : '운행 대기') : '조회 실패' }}
        </p>
        <!-- 발급 때 경로가 채워져도 운행을 시작할 때의 구분은 남깁니다. -->
        <p v-if="vehicle.startedWithoutRoute">사전 경로 미선택</p>
        <p v-if="vehicle.routeFrom && vehicle.routeTo">{{ vehicle.routeFrom }} → {{ vehicle.routeTo }}</p>
        <p v-if="gpsStatus" aria-live="polite">GPS {{ gpsStatus }}</p>
        <button
            v-if="gpsStatus === '위치 추적 안 함'"
            class="admin-auth__action admin-auth__action--secondary"
            :disabled="busy"
            @click="$emit('track')"
        >
            GPS 추적 시작
        </button>
        <button
            class="admin-auth__action driver-vehicle__operation"
            :disabled="busy || !operationEnabled"
            :title="operationEnabled ? undefined : '차량 등록 및 운행 상태를 확인해 주세요.'"
            @click="$emit('operation')"
        >
            {{ vehicle.running ? '운행 종료' : '운행 시작' }}
        </button>
        <!-- 시설 진입 승인으로 필증을 사용한 운행만 다음 도착지를 받을 수 있습니다. -->
        <button
            v-if="vehicle.running && vehicle.canSelectDestination"
            type="button"
            class="admin-auth__action admin-auth__action--secondary driver-vehicle__operation"
            :disabled="busy"
            @click="$emit('select-destination')"
        >
            도착지 선택
        </button>
    </article>
</template>
