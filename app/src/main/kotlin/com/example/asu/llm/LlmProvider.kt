package com.example.asu.llm

/** Backward-compatible alias; the contract itself lives in core to avoid feature cycles. */
typealias LlmProvider = com.example.asu.core.LlmProvider

class LlmException(message: String) : Exception(message)
