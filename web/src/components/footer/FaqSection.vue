<script setup lang="ts">
import { computed } from 'vue'
import { useAccordion } from '@/composables/useAccordion'
import SectionHeading from '@/components/shared/SectionHeading.vue'
import { useLanguage } from '@/composables/useLanguage'
import FaqItem from './FaqItem.vue'

interface Question {
  id: string
  question: string
  answer: string
}

const { text } = useLanguage()

const questions = computed<Question[]>(() => [
  { id: 'discovery', question: text('faq.discovery.q'), answer: text('faq.discovery.a') },
  { id: 'latency', question: text('faq.latency.q'), answer: text('faq.latency.a') },
  { id: 'screen-off', question: text('faq.screen.q'), answer: text('faq.screen.a') },
  { id: 'pairing', question: text('faq.pairing.q'), answer: text('faq.pairing.a') },
  { id: 'encryption', question: text('faq.encryption.q'), answer: text('faq.encryption.a') },
  { id: 'transport', question: text('faq.transport.q'), answer: text('faq.transport.a') },
  { id: 'microphone', question: text('faq.microphone.q'), answer: text('faq.microphone.a') },
  { id: 'platforms', question: text('faq.platforms.q'), answer: text('faq.platforms.a') },
])

const { isOpen, toggle } = useAccordion()
</script>

<template>
  <section id="faq" class="flex flex-col items-center justify-center gap-y-10 px-4 py-20 sm:px-6 sm:py-24 lg:px-10">
    <SectionHeading :eyebrow="text('faq.eyebrow')" :title="text('faq.title')" />
    <ul class="flex w-full max-w-3xl flex-col gap-y-3">
      <FaqItem
        v-for="entry in questions"
        :key="entry.id"
        :id="entry.id"
        :question="entry.question"
        :answer="entry.answer"
        :is-open="isOpen(entry.id)"
        @toggle="toggle(entry.id)"
      />
    </ul>
  </section>
</template>
