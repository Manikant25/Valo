package com.manikant.valo.core.data.llm

import kotlinx.coroutines.flow.MutableStateFlow

/** Records what was scheduled; nothing runs until the test calls `runModelWork` itself. */
class FakeModelWorkScheduler : ModelWorkScheduler {
    override val state = MutableStateFlow(ModelWorkState.Idle)

    val scheduled = mutableListOf<Pair<ModelWorkRequest, Boolean>>()
    val whenCharging = mutableListOf<ModelWorkRequest>()
    var cancels = 0
    var pauses = 0
    var resumes = 0

    override fun schedule(request: ModelWorkRequest, replace: Boolean) {
        scheduled += request to replace
    }

    override fun continueWhenCharging(request: ModelWorkRequest) {
        whenCharging += request
    }

    override fun cancel() {
        cancels++
    }

    override fun pause() {
        pauses++
    }

    override fun resume() {
        resumes++
    }
}
