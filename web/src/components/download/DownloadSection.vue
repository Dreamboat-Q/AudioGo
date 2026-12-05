<script setup lang="ts">
import SectionHeading from '@/components/shared/SectionHeading.vue'
import { useLanguage } from '@/composables/useLanguage'
import AndroidDownload from './AndroidDownload.vue'
import PcDownload from './PcDownload.vue'

const { text } = useLanguage()
</script>

<template>
  <section id="download" class="flex flex-col items-center justify-center gap-y-10 px-4 py-20 sm:px-6 sm:py-24 lg:px-10">
    <SectionHeading
      :eyebrow="text('download.eyebrow')"
      :title="text('download.title')"
      :subtitle="text('download.subtitle')"
    />
    <div class="grid w-full max-w-5xl grid-cols-1 items-start gap-4 sm:gap-5 md:grid-cols-2">
      <PcDownload />
      <AndroidDownload />
    </div>
    <p class="max-w-3xl text-center font-mono text-xs leading-relaxed text-muted-foreground">
      {{ text('download.note') }}
    </p>
  </section>
</template>
