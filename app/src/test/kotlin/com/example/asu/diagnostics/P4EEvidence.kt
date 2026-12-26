package com.example.asu.diagnostics

import java.io.File

internal fun p4e1EvidenceRoot(): File =
    File(System.getProperty("asu.evidence.root") ?: "/workspace/asu-android-goal-003a-p4e1/evidence")
