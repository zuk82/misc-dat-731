package com.example.asu.diagnostics

import java.io.File

internal fun p4e1EvidenceRoot(): File =
    File(System.getProperty("asu.evidence.root") ?: "build/reports/asu-diagnostics")
