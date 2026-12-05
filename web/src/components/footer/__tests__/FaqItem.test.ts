import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import FaqItem from '../FaqItem.vue'

describe('FaqItem accessibility ids', () => {
  it('uses the stable FAQ key when a question is written in Chinese', () => {
    const wrapper = mount(FaqItem, {
      props: {
        id: 'discovery',
        question: '手机找不到电脑怎么办？',
        answer: '请确认两台设备连接到同一无线网络。',
        isOpen: true,
      },
    })

    const button = wrapper.get('button')
    const panelId = button.attributes('aria-controls')

    expect(panelId).toBe('faq-panel-discovery')
    expect(wrapper.get('p').attributes('id')).toBe('faq-panel-discovery')
  })

  it('keeps different FAQ entries on distinct panels', () => {
    const first = mount(FaqItem, {
      props: {
        id: 'discovery',
        question: '手机找不到电脑怎么办？',
        answer: '答案一',
        isOpen: true,
      },
    })
    const second = mount(FaqItem, {
      props: {
        id: 'latency',
        question: '延迟数字代表什么？',
        answer: '答案二',
        isOpen: false,
      },
    })

    expect(first.get('button').attributes('aria-controls')).not.toBe(
      second.get('button').attributes('aria-controls'),
    )
    expect(first.get('p').attributes('id')).toBe('faq-panel-discovery')
    expect(second.get('p').attributes('id')).toBe('faq-panel-latency')
  })
})
