package com.google.common.util.concurrent

import java.util.concurrent.Executor

class ListenableFuture<T>(private val v: T) { fun get(): T = v; fun addListener(r: Runnable, e: Executor) = e.execute(r) }
