package com.modosimples.launcher

/**
 * The function is slow (system calls, disk, network): call it off the main thread.
 * The `SlowCallOnMainThread` lint rule (module `lint-checks`) breaks the build when it's called
 * straight from onCreate, onResume, onDraw, a click and other main-thread callbacks.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.FUNCTION)
annotation class BackgroundThread
