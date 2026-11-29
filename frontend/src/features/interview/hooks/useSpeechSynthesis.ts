import { useState, useEffect, useRef, useCallback } from 'react'

export interface SpeechSpeakOptions {
  forceRepeat?: boolean
  onEnd?: () => void
  onError?: () => void
  onTimeout?: () => void
}

export interface UseSpeechSynthesisResult {
  speak: (
    text: string,
    questionId?: string,
    forceRepeatOrOptions?: boolean | SpeechSpeakOptions,
    onEndCallback?: () => void,
    options?: Omit<SpeechSpeakOptions, 'forceRepeat' | 'onEnd'>
  ) => void
  cancel: () => void
  replay: (text: string, questionId?: string) => void
  unlockAudio: () => void
  markSpoken: (id: string) => void
  isSpeaking: boolean
  isSupported: boolean
  lastSpokenQuestionId: string | null
}

interface SpeechQueueItem {
  id: string
  text: string
  onStart?: () => void
  onEnd?: () => void
  onError?: () => void
  onTimeout?: () => void
}

/**
 * Clean markdown and syntax tokens so browser TTS speaks natural, fluid English dialogue
 */
function cleanTextForSpeech(rawText: string): string {
  if (!rawText) return ''
  return rawText
    .replace(/```[a-zA-Z0-9]*\n?([\s\S]*?)```/g, 'Refer to the code displayed on your screen.')
    .replace(/`([^`]+)`/g, '$1')
    .replace(/(\*\*|\*|__|_)(.*?)\1/g, '$2')
    .replace(/\[([^\]]+)\]\([^)]+\)/g, '$1')
    .replace(/^[#*>-]\s+/gm, '')
    .replace(/\n+/g, ' ')
    .replace(/\s{2,}/g, ' ')
    .trim()
}

export function useSpeechSynthesis(
  onEnd?: () => void,
  onStart?: () => void
): UseSpeechSynthesisResult {
  const [isSpeaking, setIsSpeaking] = useState(false)
  const [lastSpokenQuestionId, setLastSpokenQuestionId] = useState<string | null>(null)

  const onEndRef = useRef(onEnd)
  const onStartRef = useRef(onStart)
  const fallbackTimeoutRef = useRef<number | null>(null)

  // Distinct utterance lifecycle tracking sets
  const queueRef = useRef<SpeechQueueItem[]>([])
  const queuedIdsRef = useRef<Set<string>>(new Set())
  const activeIdRef = useRef<string | null>(null)
  const completedIdsRef = useRef<Set<string>>(new Set())
  const cancelledIdsRef = useRef<Set<string>>(new Set())
  const failedIdsRef = useRef<Set<string>>(new Set())
  const isProcessingQueueRef = useRef(false)
  const activeUtteranceRef = useRef<SpeechSynthesisUtterance | null>(null)
  const voicesRef = useRef<SpeechSynthesisVoice[]>([])
  const processNextInQueueRef = useRef<() => void>(() => {})

  useEffect(() => {
    onEndRef.current = onEnd
    onStartRef.current = onStart
  }, [onEnd, onStart])

  const isSupported = typeof window !== 'undefined' && 'speechSynthesis' in window

  const populateVoices = useCallback(() => {
    if (!isSupported) return
    try {
      const available = window.speechSynthesis.getVoices()
      if (available && available.length > 0) {
        voicesRef.current = available
      }
    } catch {
      // Ignore
    }
  }, [isSupported])

  const getPreferredVoice = useCallback((): SpeechSynthesisVoice | null => {
    const voices =
      voicesRef.current.length > 0
        ? voicesRef.current
        : isSupported
          ? window.speechSynthesis.getVoices()
          : []
    if (!voices || voices.length === 0) return null

    const preferredFemaleVoice = voices.find(
      (v) =>
        v.lang.startsWith('en') &&
        (v.name.includes('Samantha') ||
          v.name.includes('Jenny') ||
          v.name.includes('Victoria') ||
          v.name.includes('Zira') ||
          v.name.includes('Karen') ||
          v.name.includes('Female') ||
          v.name.includes('Google UK English Female') ||
          v.name.includes('Microsoft Jenny') ||
          v.name.includes('Microsoft Zira') ||
          v.name.includes('Google US English'))
    )
    if (preferredFemaleVoice) return preferredFemaleVoice

    const englishFemaleHeuristic = voices.find(
      (v) => v.lang.startsWith('en') && /female|woman|girl|natural|aria|libby|sonia/i.test(v.name)
    )
    if (englishFemaleHeuristic) return englishFemaleHeuristic

    return voices.find((v) => v.lang.startsWith('en-US')) || voices.find((v) => v.lang.startsWith('en')) || voices[0]
  }, [isSupported])

  // Cancel all ongoing and queued speech and suppress normal completion callbacks
  const cancel = useCallback(() => {
    if (fallbackTimeoutRef.current !== null) {
      window.clearTimeout(fallbackTimeoutRef.current)
      fallbackTimeoutRef.current = null
    }

    if (activeIdRef.current) {
      cancelledIdsRef.current.add(activeIdRef.current)
    }
    queueRef.current.forEach((item) => {
      if (item.id) {
        cancelledIdsRef.current.add(item.id)
      }
    })

    queueRef.current = []
    queuedIdsRef.current.clear()
    activeIdRef.current = null
    isProcessingQueueRef.current = false
    activeUtteranceRef.current = null

    if (isSupported) {
      try {
        window.speechSynthesis.cancel()
      } catch {
        // Ignore cancellation errors
      }
    }
    setIsSpeaking(false)
  }, [isSupported])

  const markSpoken = useCallback((id: string) => {
    if (!id) return
    completedIdsRef.current.add(id)
    setLastSpokenQuestionId(id)
  }, [])

  const processNextInQueue = useCallback(() => {
    if (!isSupported) {
      queueRef.current = []
      queuedIdsRef.current.clear()
      activeIdRef.current = null
      isProcessingQueueRef.current = false
      setIsSpeaking(false)
      onEndRef.current?.()
      return
    }

    if (queueRef.current.length === 0) {
      isProcessingQueueRef.current = false
      activeUtteranceRef.current = null
      activeIdRef.current = null
      setIsSpeaking(false)
      if (fallbackTimeoutRef.current !== null) {
        window.clearTimeout(fallbackTimeoutRef.current)
        fallbackTimeoutRef.current = null
      }
      onEndRef.current?.()
      return
    }

    isProcessingQueueRef.current = true
    const currentItem = queueRef.current[0]
    const spokenText = cleanTextForSpeech(currentItem.text)

    if (!spokenText) {
      queuedIdsRef.current.delete(currentItem.id)
      queueRef.current.shift()
      processNextInQueueRef.current()
      return
    }

    try {
      if (window.speechSynthesis.paused) {
        window.speechSynthesis.resume()
      }

      const utterance = new SpeechSynthesisUtterance(spokenText)
      utterance.lang = 'en-US'
      utterance.rate = 1.0
      utterance.pitch = 1.0

      const voice = getPreferredVoice()
      if (voice) {
        utterance.voice = voice
      }

      activeIdRef.current = currentItem.id
      queuedIdsRef.current.delete(currentItem.id)
      cancelledIdsRef.current.delete(currentItem.id)
      failedIdsRef.current.delete(currentItem.id)

      let settled = false
      const settleCleanup = () => {
        if (settled) return false
        settled = true
        if (fallbackTimeoutRef.current !== null) {
          window.clearTimeout(fallbackTimeoutRef.current)
          fallbackTimeoutRef.current = null
        }
        if (activeUtteranceRef.current === utterance) {
          activeUtteranceRef.current = null
        }
        if (activeIdRef.current === currentItem.id) {
          activeIdRef.current = null
        }
        if (queueRef.current.length > 0 && queueRef.current[0].id === currentItem.id) {
          queueRef.current.shift()
        }
        return true
      }

      utterance.onstart = () => {
        if (activeUtteranceRef.current !== utterance) return
        setIsSpeaking(true)
        if (currentItem.id) {
          setLastSpokenQuestionId(currentItem.id)
        }
        currentItem.onStart?.()
        onStartRef.current?.()
      }

      utterance.onend = () => {
        if (activeUtteranceRef.current !== utterance || cancelledIdsRef.current.has(currentItem.id)) {
          return
        }
        if (!settleCleanup()) return
        if (currentItem.id) {
          completedIdsRef.current.add(currentItem.id)
        }
        currentItem.onEnd?.()
        processNextInQueueRef.current()
      }

      utterance.onerror = (e) => {
        if (activeUtteranceRef.current !== utterance || cancelledIdsRef.current.has(currentItem.id)) {
          return
        }
        console.warn('[useSpeechSynthesis] utterance.onerror:', e)
        if (!settleCleanup()) return
        if (currentItem.id) {
          failedIdsRef.current.add(currentItem.id)
        }
        setIsSpeaking(false)
        currentItem.onError?.()
        processNextInQueueRef.current()
      }

      activeUtteranceRef.current = utterance

      // Safety fallback watchdog: clears stuck utterance and reports explicit timeout WITHOUT calling onEnd
      const estimatedDurationMs = Math.max(4000, (spokenText.length / 14) * 1000)
      fallbackTimeoutRef.current = window.setTimeout(() => {
        if (activeUtteranceRef.current !== utterance || cancelledIdsRef.current.has(currentItem.id)) {
          return
        }
        console.warn('[useSpeechSynthesis] Speech watchdog triggered; terminating stalled utterance without firing onEnd')
        if (!settleCleanup()) return
        if (currentItem.id) {
          failedIdsRef.current.add(currentItem.id)
        }
        setIsSpeaking(false)
        try {
          window.speechSynthesis.cancel()
        } catch {
          // Ignore cancellation errors
        }
        currentItem.onTimeout?.()
        processNextInQueueRef.current()
      }, estimatedDurationMs + 8000)

      window.speechSynthesis.speak(utterance)
    } catch (err) {
      console.warn('[useSpeechSynthesis] speak error:', err)
      if (currentItem.id) {
        failedIdsRef.current.add(currentItem.id)
      }
      queuedIdsRef.current.delete(currentItem.id)
      activeIdRef.current = null
      activeUtteranceRef.current = null
      queueRef.current.shift()
      setIsSpeaking(false)
      currentItem.onError?.()
      processNextInQueueRef.current()
    }
  }, [isSupported, getPreferredVoice])

  useEffect(() => {
    processNextInQueueRef.current = processNextInQueue
  }, [processNextInQueue])

  const unlockAudio = useCallback(() => {
    if (!isSupported) return
    try {
      if (window.speechSynthesis.paused) {
        window.speechSynthesis.resume()
      }
      populateVoices()
    } catch {
      // Ignore
    }
  }, [isSupported, populateVoices])

  const speak = useCallback(
    (
      text: string,
      questionId?: string,
      forceRepeatOrOptions: boolean | SpeechSpeakOptions = false,
      onEndCallback?: () => void,
      extraOptions?: Omit<SpeechSpeakOptions, 'forceRepeat' | 'onEnd'>
    ) => {
      const opts: SpeechSpeakOptions =
        typeof forceRepeatOrOptions === 'object'
          ? forceRepeatOrOptions
          : {
            forceRepeat: forceRepeatOrOptions,
            onEnd: onEndCallback,
            onError: extraOptions?.onError,
            onTimeout: extraOptions?.onTimeout,
          }

      const forceRepeat = Boolean(opts.forceRepeat)
      const resolvedOnEnd = opts.onEnd
      const resolvedOnError = opts.onError
      const resolvedOnTimeout = opts.onTimeout

      if (!isSupported) {
        resolvedOnEnd?.()
        onEndRef.current?.()
        return
      }

      const msgId = questionId || text.trim()

      // Duplicate ID suppression: ignore repeat request unless explicitly forced.
      // Never invoke onEnd here synchronously when item is already queued or playing.
      if (msgId && !forceRepeat) {
        if (
          completedIdsRef.current.has(msgId) ||
          queuedIdsRef.current.has(msgId) ||
          activeIdRef.current === msgId
        ) {
          return
        }
      }

      if (!text || text.trim() === '') {
        if (msgId) completedIdsRef.current.add(msgId)
        resolvedOnEnd?.()
        onEndRef.current?.()
        return
      }

      if (msgId) {
        cancelledIdsRef.current.delete(msgId)
        failedIdsRef.current.delete(msgId)
        queuedIdsRef.current.add(msgId)
      }

      queueRef.current.push({
        id: msgId,
        text,
        onEnd: resolvedOnEnd,
        onError: resolvedOnError,
        onTimeout: resolvedOnTimeout,
      })

      if (!isProcessingQueueRef.current) {
        processNextInQueue()
      }
    },
    [isSupported, processNextInQueue]
  )

  const replay = useCallback(
    (text: string, questionId?: string) => {
      cancel()
      speak(text, questionId, { forceRepeat: true })
    },
    [cancel, speak]
  )

  useEffect(() => {
    if (!isSupported) return
    populateVoices()

    const handleVoicesChanged = () => {
      populateVoices()
    }

    window.speechSynthesis.addEventListener('voiceschanged', handleVoicesChanged)
    try {
      window.speechSynthesis.onvoiceschanged = handleVoicesChanged
    } catch {
      // Ignore handler registration error
    }

    return () => {
      window.speechSynthesis.removeEventListener('voiceschanged', handleVoicesChanged)
      try {
        if (window.speechSynthesis.onvoiceschanged === handleVoicesChanged) {
          window.speechSynthesis.onvoiceschanged = null
        }
      } catch {
        // Ignore handler cleanup error
      }
      if (fallbackTimeoutRef.current !== null) {
        window.clearTimeout(fallbackTimeoutRef.current)
      }
      try {
        window.speechSynthesis.cancel()
      } catch {
        // Ignore
      }
    }
  }, [isSupported, populateVoices])

  return {
    speak,
    cancel,
    replay,
    unlockAudio,
    markSpoken,
    isSpeaking,
    isSupported,
    lastSpokenQuestionId,
  }
}
