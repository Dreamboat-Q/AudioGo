<script setup lang="ts">
import { useLanguage } from '@/composables/useLanguage'

const { text } = useLanguage()
</script>

<template>
  <div class="flex flex-col items-center gap-y-2 px-4 text-center">
    <h1 class="text-2xl font-[Black_Ops_One] text-primary max-w-2xl leading-tight sm:text-3xl lg:text-4xl">
      {{ text('hero.title') }}
    </h1>
    <h2 class="text-base font-mono font-bold text-primary sm:text-lg">
      {{ text('hero.subtitle') }}
    </h2>
  </div>
</template>
