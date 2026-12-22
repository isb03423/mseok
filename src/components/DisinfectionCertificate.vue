<script setup>
import { CircleCheck, ShieldCheck, TriangleAlert } from 'lucide-vue-next'
import logo from '../assets/images/bionex-logo.png'

// 거점 미리보기 양식에 화면별 필증 정보를 채웁니다.
defineProps({
  serial: { type: String, required: true },
  details: { type: Object, required: true },
  headingTag: { type: String, default: 'h2' },
  notice: { type: String, default: '위 차량의 소독 완료 기록을 확인했습니다.' },
  // 미확인 상태 안내를 요청한 화면에는 미확인 배지의 색과 경고 아이콘을 사용합니다.
  noticeWarning: Boolean,
})

// 필증을 표시하는 모든 화면에서 항목 순서를 공통으로 관리합니다.
const fields = [
  ['성명', 'name'],
  ['연락처', 'phone'],
  ['차량번호', 'plate'],
  ['차량 용도', 'purpose'],
  ['차량 이동 경로', 'route'],
  ['소독지역', 'region'],
  ['소독시설', 'facility'],
  ['소독내용', 'treatment'],
  ['소독 일시', 'date'],
  ['소독 완료 여부', 'completion'],
]
</script>

<template>
  <article class="disinfection-certificate">
    <img :src="logo" alt="BIONEX" width="2170" height="725" />
    <ShieldCheck class="disinfection-certificate__shield" aria-hidden="true" />
    <component :is="headingTag" class="disinfection-certificate__title">소독필증</component>
    <table aria-label="소독필증 상세">
      <tbody>
        <tr>
          <th scope="row">필증번호</th>
          <td>{{ serial }}</td>
        </tr>
        <tr v-for="[label, key] in fields" :key="key">
          <th scope="row">{{ label }}</th>
          <td><slot :name="key">{{ details[key] || '—' }}</slot></td>
        </tr>
      </tbody>
    </table>
    <!-- 작성 화면처럼 별도 상태 표시가 있는 경우 빈 안내 문구로 박스를 숨길 수 있습니다. -->
    <p v-if="notice" class="disinfection-certificate__notice" :class="{ 'disinfection-certificate__notice--unconfirmed': noticeWarning }">
      <component :is="noticeWarning ? TriangleAlert : CircleCheck" :size="18" aria-hidden="true" />{{ notice }}
    </p>
  </article>
</template>
