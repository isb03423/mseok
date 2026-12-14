<script setup>
// props는 부모가 자식에게 전달하는 값입니다. 같은 카드에 제목과 내용을 바꿔 넣을 수 있습니다.
defineProps({
  title: { type: String, required: true },
  value: { type: String, required: true },
})
</script>

<template>
  <!-- 중괄호 표현식은 부모에게 받은 값을 화면의 텍스트로 표시합니다. -->
  <article class="dashboard-card">
    <h2>{{ title }}</h2>
    <p>{{ value }}</p>
  </article>
</template>
