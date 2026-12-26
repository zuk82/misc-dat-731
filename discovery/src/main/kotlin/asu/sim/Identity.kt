package asu.sim

data class Component(val pkg: String, val activity: String) {
    init { require(pkg.isNotBlank() && activity.isNotBlank()) }
}

enum class Reason { EXPLICIT, PREFERENCE, RANK }

class DocId
