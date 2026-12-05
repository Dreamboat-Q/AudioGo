<script setup lang="ts">
import { watchEffect } from 'vue'
import '@fontsource/black-ops-one'
import LandingView from './views/LandingView.vue'
import { useLanguage } from './composables/useLanguage'

const { text, language } = useLanguage()

watchEffect(() => {
  if (typeof document === 'undefined') return

  document.documentElement.lang = language.value
  document.title = text('meta.title')

  const description = document.querySelector<HTMLMetaElement>('meta[name="description"]')
  if (description) description.content = text('meta.description')

  const ogTitle = document.querySelector<HTMLMetaElement>('meta[property="og:title"]')
  if (ogTitle) ogTitle.content = text('meta.ogTitle')

  const ogDescription = document.querySelector<HTMLMetaElement>('meta[property="og:description"]')
  if (ogDescription) ogDescription.content = text('meta.ogDescription')
})
</script>

<template>
  <LandingView />
</template>
