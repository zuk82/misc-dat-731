package com.example.asu.core

/** Small presentation-neutral task summary passed to UI/status integrations. */
data class TaskStatusSnapshot(
    val status: String,
    val completedSteps: Int,
    val totalSteps: Int
)
