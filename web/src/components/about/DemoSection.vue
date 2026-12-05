<script setup lang="ts">
import { computed } from 'vue'
import SectionHeading from '@/components/shared/SectionHeading.vue'
import { useLanguage } from '@/composables/useLanguage'

const { text } = useLanguage()

const steps = computed(() => [
  { title: text('demo.step1.title'), body: text('demo.step1.body') },
  { title: text('demo.step2.title'), body: text('demo.step2.body') },
  { title: text('demo.step3.title'), body: text('demo.step3.body') },
  { title: text('demo.step4.title'), body: text('demo.step4.body') },
])
</script>

<template>
  <section id="demo" class="flex flex-col items-center justify-center gap-y-10 px-4 py-20 sm:px-6 sm:py-24 lg:px-10">
    <SectionHeading
      :eyebrow="text('demo.eyebrow')"
      :title="text('demo.title')"
      :subtitle="text('demo.subtitle')"
    />
    <ol class="grid w-full max-w-5xl grid-cols-1 gap-3 sm:grid-cols-2">
      <li v-for="(step, index) in steps" :key="step.title" class="offset-shadow flex gap-4 border border-primary bg-card p-5">
        <span class="font-mono flex size-8 shrink-0 items-center justify-center border border-primary bg-secondary text-sm font-bold text-primary">{{ index + 1 }}</span>
        <div class="flex flex-col gap-y-2">
          <h3 class="font-mono text-sm font-bold text-primary">{{ step.title }}</h3>
          <p class="font-mono text-xs leading-relaxed text-secondary-foreground">{{ step.body }}</p>
        </div>
      </li>
    </ol>
    <p class="max-w-3xl text-center font-mono text-xs leading-relaxed text-muted-foreground">
      {{ text('demo.note') }}
    </p>
  </section>
</template>
