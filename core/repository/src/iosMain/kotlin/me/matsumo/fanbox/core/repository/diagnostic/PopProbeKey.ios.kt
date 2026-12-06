package me.matsumo.fanbox.core.repository.diagnostic

actual fun loadOrCreatePopProbeKey(): StoredPopProbeKey = error("PoP probe is not supported on iOS")

actual fun generatePopProbeKey(): PopProbeKey = error("PoP probe is not supported on iOS")
