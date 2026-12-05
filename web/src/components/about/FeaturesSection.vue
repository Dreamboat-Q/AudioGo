<script setup lang="ts">
import { computed, type Component } from 'vue'
import {
  ActivityIcon,
  LayersIcon,
  ShieldCheckIcon,
  SlidersHorizontalIcon,
  SmartphoneIcon,
  WifiIcon,
} from '@lucide/vue'
import SectionHeading from '@/components/shared/SectionHeading.vue'
import { useLanguage } from '@/composables/useLanguage'
import FeatureCard from './FeatureCard.vue'

interface Feature {
  icon: Component
  title: string
  body: string
  tag: string
}

const { text } = useLanguage()

const features = computed<Feature[]>(() => [
  {
    icon: SmartphoneIcon,
    title: text('features.phones.title'),
    body: text('features.phones.body'),
    tag: text('features.phones.tag'),
  },
  {
    icon: WifiIcon,
    title: text('features.wifi.title'),
    body: text('features.wifi.body'),
    tag: text('features.wifi.tag'),
  },
  {
    icon: ActivityIcon,
    title: text('features.buffer.title'),
    body: text('features.buffer.body'),
    tag: text('features.buffer.tag'),
  },
  {
    icon: ShieldCheckIcon,
    title: text('features.pairing.title'),
    body: text('features.pairing.body'),
    tag: text('features.pairing.tag'),
  },
  {
    icon: LayersIcon,
    title: text('features.capture.title'),
    body: text('features.capture.body'),
    tag: text('features.capture.tag'),
  },
  {
    icon: SlidersHorizontalIcon,
    title: text('features.quality.title'),
    body: text('features.quality.body'),
    tag: text('features.quality.tag'),
  },
])

const specs = computed(() => [
  text('features.spec1'),
  text('features.spec2'),
  text('features.spec3'),
])
</script>

<template>
  <section id="features" class="flex flex-col items-center justify-center gap-y-10 px-4 py-20 sm:px-6 sm:py-24 lg:px-10">
    <SectionHeading
      :eyebrow="text('features.eyebrow')"
      :title="text('features.title')"
      :subtitle="text('features.subtitle')"
    />

    <ul class="grid w-full max-w-6xl grid-cols-1 gap-4 sm:gap-5 md:grid-cols-2 lg:grid-cols-3">
      <FeatureCard
        v-for="feature in features"
        :key="feature.title"
        :icon="feature.icon"
        :title="feature.title"
        :body="feature.body"
        :tag="feature.tag"
      />
    </ul>

    <ul class="flex w-full max-w-6xl flex-col divide-y divide-border border border-primary bg-secondary sm:flex-row sm:divide-x sm:divide-y-0">
      <li v-for="spec in specs" :key="spec" class="font-mono flex-1 px-4 py-3 text-center text-xs font-bold text-secondary-foreground sm:text-sm">
        {{ spec }}
      </li>
    </ul>
  </section>
</template>
