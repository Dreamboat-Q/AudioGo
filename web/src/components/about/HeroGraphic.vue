<script setup lang="ts">
import { MonitorIcon, SmartphoneIcon, WifiIcon } from '@lucide/vue'
import { useLanguage } from '@/composables/useLanguage'

const { text } = useLanguage()
</script>

<template>
  <div class="flex flex-row items-center justify-center gap-x-3 sm:gap-x-8">
    <div class="relative flex flex-col items-center">
      <MonitorIcon class="text-primary size-20 bg-background sm:size-24" />
      <span class="font-mono absolute top-[12.5%] bottom-[29.2%] left-[8.3%] right-[8.3%] flex flex-col items-center justify-center text-foreground text-[0.5rem] leading-tight font-semibold pointer-events-none">
        <span>{{ text('hero.windows') }}</span>
        <span>{{ text('hero.capture') }}</span>
      </span>
    </div>
    <div class="flex flex-col items-center gap-y-2">
      <WifiIcon class="text-primary size-7 sm:size-8" />
      <svg class="text-primary w-20 sm:w-30" xmlns="http://www.w3.org/2000/svg" width="120" height="24" viewBox="-60 -12 120 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
        <line x1="-40" y1="0" x2="40" y2="0" />
        <polyline points="33 -7 40 0 33 7" />
      </svg>
      <span class="font-mono font-bold text-primary text-xs sm:text-sm">WI-FI / LAN</span>
    </div>
    <div class="relative flex flex-col items-center pt-6">
      <SmartphoneIcon class="text-primary size-14 bg-background sm:size-18" />
      <span class="font-mono absolute top-[10%] text-[0.55rem] text-foreground">{{ text('hero.android') }}</span>
    </div>
  </div>
</template>
