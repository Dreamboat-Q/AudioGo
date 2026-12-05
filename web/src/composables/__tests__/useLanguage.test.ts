import { afterEach, describe, expect, it } from 'vitest'
import { language, setLanguage, toggleLanguage } from '../useLanguage'

describe('useLanguage', () => {
  afterEach(() => {
    setLanguage('en')
    window.localStorage.clear()
  })

  it('persists the selected language and updates the document language', () => {
    setLanguage('zh-CN')

    expect(language.value).toBe('zh-CN')
    expect(window.localStorage.getItem('audio-go-language')).toBe('zh-CN')
    expect(document.documentElement.lang).toBe('zh-CN')
  })

  it('toggles between Simplified Chinese and English', () => {
    setLanguage('en')
    toggleLanguage()
    expect(language.value).toBe('zh-CN')

    toggleLanguage()
    expect(language.value).toBe('en')
    expect(window.localStorage.getItem('audio-go-language')).toBe('en')
  })
})
