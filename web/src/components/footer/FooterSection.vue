<script setup lang="ts">
import { computed } from 'vue'
import { CodeIcon, DownloadIcon, ExternalLinkIcon, ScaleIcon } from '@lucide/vue'
import { useLanguage } from '@/composables/useLanguage'
import { links } from '@/core/links'

interface FooterLink {
  label: string
  href: string
}

const { text } = useLanguage()

const projectLinks = computed<FooterLink[]>(() => [
  { label: text('footer.source'), href: links.repo },
  { label: text('footer.testBuilds'), href: links.testBuilds },
  { label: text('footer.issue'), href: links.issues },
])

const pageLinks = computed<FooterLink[]>(() => [
  { label: text('footer.features'), href: '#features' },
  { label: text('footer.how'), href: '#demo' },
  { label: text('footer.development'), href: '#download' },
  { label: text('footer.faq'), href: '#faq' },
])
</script>

<template>
  <footer class="bg-foreground text-accent">
    <div class="mx-auto flex max-w-6xl flex-col gap-8 px-4 py-10 sm:px-6 sm:py-12 md:flex-row md:justify-between lg:px-10">
      <div class="flex flex-col gap-y-3 md:max-w-md">
        <div class="flex items-center gap-x-2">
          <img src="../../assets/images/logo.svg" width="36" height="36" alt="Audio-Go" class="size-9" />
          <span class="font-[Black_Ops_One] text-lg text-secondary">Audio-Go</span>
        </div>
        <p class="font-mono text-xs leading-relaxed text-accent sm:text-sm">
          {{ text('footer.description') }}
        </p>
      </div>
      <nav class="grid grid-cols-2 gap-8 sm:gap-12">
        <div class="flex flex-col gap-y-3">
          <h3 class="font-mono text-xs font-bold uppercase tracking-[0.2em] text-secondary">{{ text('footer.project') }}</h3>
          <ul class="flex flex-col gap-y-2">
            <li v-for="link in projectLinks" :key="link.label">
              <a :href="link.href" target="_blank" rel="noreferrer" class="font-mono flex items-center gap-x-1.5 text-xs text-accent transition-colors sm:text-sm sm:hover:text-secondary">
                <span>{{ link.label }}</span>
                <ExternalLinkIcon class="size-3 shrink-0" />
              </a>
            </li>
          </ul>
        </div>
        <div class="flex flex-col gap-y-3">
          <h3 class="font-mono text-xs font-bold uppercase tracking-[0.2em] text-secondary">{{ text('footer.page') }}</h3>
          <ul class="flex flex-col gap-y-2">
            <li v-for="link in pageLinks" :key="link.label">
              <a :href="link.href" class="font-mono text-xs text-accent transition-colors sm:text-sm sm:hover:text-secondary">{{ link.label }}</a>
            </li>
          </ul>
        </div>
      </nav>
    </div>
    <div class="border-t border-accent/20">
      <div class="mx-auto flex max-w-6xl flex-col items-center gap-3 px-4 py-5 sm:flex-row sm:justify-between sm:px-6 lg:px-10">
        <div class="flex flex-col items-center gap-y-1 text-xs">
          <span class="font-mono text-center text-accent">{{ text('footer.platform') }}</span>
          <div class="flex flex-row gap-x-1 items-center">
            <ScaleIcon class="size-4" />
            <a href="https://github.com/Dreamboat-Q/Audio-Go/blob/work/audio-go-integration/LICENSE" target="_blank" rel="noreferrer">GPL-3.0-or-later</a>
          </div>
        </div>
        <div class="flex items-center gap-x-2">
          <a :href="links.testBuilds" target="_blank" rel="noreferrer" class="font-mono flex items-center gap-x-1.5 border border-accent/30 px-3 py-1.5 text-xs text-accent transition-colors sm:hover:border-accent sm:hover:bg-accent/10">
            <DownloadIcon class="size-3.5" />
            <span>{{ text('footer.download') }}</span>
          </a>
          <a :href="links.repo" target="_blank" rel="noreferrer" class="font-mono flex items-center gap-x-1.5 border border-accent/30 px-3 py-1.5 text-xs text-accent transition-colors sm:hover:border-accent sm:hover:bg-accent/10">
            <CodeIcon class="size-3.5" />
            <span>{{ text('footer.sourceButton') }}</span>
          </a>
        </div>
      </div>
    </div>
  </footer>
</template>
