<script setup lang="ts">
import { useLanguage } from '@/composables/useLanguage'

const { language, toggleLanguage } = useLanguage()
</script>

<template>
  <button
    type="button"
    class="font-mono border border-accent/40 px-2.5 py-1.5 text-xs font-bold text-secondary transition-colors hover:bg-accent/10"
    :aria-label="language === 'en' ? '切换到简体中文' : 'Switch to English'"
    @click="toggleLanguage"
  >
    {{ language === 'en' ? '简体中文' : 'English' }}
  </button>
</template>
