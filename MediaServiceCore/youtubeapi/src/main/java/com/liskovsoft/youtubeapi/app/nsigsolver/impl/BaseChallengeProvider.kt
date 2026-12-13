package com.liskovsoft.youtubeapi.app.nsigsolver.impl

import com.eclipsesource.v8.V8
import com.eclipsesource.v8.V8ScriptExecutionException
import com.liskovsoft.sharedutils.mylogger.Log
import com.liskovsoft.youtubeapi.app.nsigsolver.common.loadScript
import com.liskovsoft.youtubeapi.app.nsigsolver.common.withLock
import com.liskovsoft.youtubeapi.app.nsigsolver.provider.JsChallengeProviderError
import com.liskovsoft.youtubeapi.app.nsigsolver.runtime.JsRuntimeChalBaseJCP
import com.liskovsoft.youtubeapi.app.nsigsolver.runtime.Script
import com.liskovsoft.youtubeapi.app.nsigsolver.runtime.ScriptSource
import com.liskovsoft.youtubeapi.app.nsigsolver.runtime.ScriptType
import com.liskovsoft.youtubeapi.app.nsigsolver.runtime.ScriptVariant

internal abstract class BaseChallengeProvider: JsRuntimeChalBaseJCP() {
    private val tag = BaseChallengeProvider::class.simpleName
    private val v8NpmLibFilename = listOf("${libPrefix}polyfill.js", "${libPrefix}meriyah-6.1.4.min.js", "${libPrefix}astring-1.9.0.min.js")
    private var v8Runtime: V8? = null
    private val v8Lock = Any()
    // TUBIO: long-lived runtime with the preprocessed player already compiled (see runPreparedRuntime)
    private var preparedRuntime: V8? = null
    private var preparedPlayerUrl: String? = null

    override fun iterScriptSources(): Sequence<Pair<ScriptSource, (ScriptType) -> Script?>> = sequence {
        for ((source, func) in super.iterScriptSources()) {
            if (source == ScriptSource.WEB || source == ScriptSource.BUILTIN)
                yield(Pair(ScriptSource.BUILTIN, ::v8NpmSource))
            yield(Pair(source, func))
        }
    }

    private fun v8NpmSource(scriptType: ScriptType): Script? {
        if (scriptType != ScriptType.LIB)
            return null
        // V8-specific lib scripts that uses Deno NPM imports
        val code = loadScript(v8NpmLibFilename, "Failed to read v8 challenge solver lib script")
        return Script(scriptType, ScriptVariant.V8_NPM, ScriptSource.BUILTIN, scriptVersion, code)
    }

    override fun runJsRuntime(stdin: String): String {
        synchronized(v8Lock) {
            initRuntime()

            val result = runV8(stdin)

            shutdownIfNeeded()

            return result
        }
    }

    override fun runPreparedRuntime(playerUrl: String, preprocessedPlayer: () -> String?, requestsJson: String): String? {
        synchronized(v8Lock) {
            try {
                val runtime = preparedRuntime ?: createPreparedRuntime()

                return runtime.withLock { v8 ->
                    if (preparedPlayerUrl != playerUrl) {
                        // Not preprocessed yet (first run of a new player version): the regular path does it
                        val player = preprocessedPlayer() ?: return null
                        preparedPlayerUrl = null
                        // Passed as a native string: no JSON escaping in Java, no string literal parsing in V8
                        v8.add("__tubioPlayerCode", player)
                        v8.executeVoidScript(PREPARED_LOAD_SCRIPT)
                        preparedPlayerUrl = playerUrl
                    }

                    v8.executeStringScript("JSON.stringify(__tubioSolve($requestsJson));")
                }
            } catch (e: Throwable) {
                Log.e(tag, "Prepared runtime failed, using the regular one: ${e.message}")
                disposePreparedRuntime()
                return null
            }
        }
    }

    private fun createPreparedRuntime(): V8 {
        val runtime = V8.createV8Runtime()
        preparedRuntime = runtime
        preparedPlayerUrl = null
        runtime.withLock {
            it.executeVoidScript(constructCommonStdin())
            it.executeVoidScript(PREPARED_HELPERS_SCRIPT)
        }
        return runtime
    }

    private fun disposePreparedRuntime() {
        val runtime = preparedRuntime ?: return
        preparedRuntime = null
        preparedPlayerUrl = null

        try {
            runtime.withLock {
                it.release(false)
            }
        } catch (e: Throwable) {
            Log.e(tag, "Can't release the prepared runtime: ${e.message}")
        }
    }

    private fun runV8(stdin: String): String {
        val runtime = v8Runtime ?: throw JsChallengeProviderError("V8 runtime not initialized yet")
        try {
            return runtime.withLock {
                it.executeStringScript(stdin) ?: throw JsChallengeProviderError("V8 runtime error: empty response")
            }
        } catch (e: V8ScriptExecutionException) {
            if (e.message?.contains("Invalid or unexpected token") ?: false)
                ie.cache.clear(cacheSection) // cached data broken?
            throw JsChallengeProviderError("V8 runtime error: ${e.message}", e)
        }
    }

    private fun initRuntime() {
        if (v8Runtime != null)
            return
        v8Runtime = V8.createV8Runtime()
        runV8(constructCommonStdin()) // ignore the result, just warm up
    }

    private fun disposeRuntime() {
        val runtime = v8Runtime ?: return

        // NOTE: getting lock fixes "Invalid V8 thread access: the locker has been released!"
        runtime.withLock {
            it.release(false)
        }
        v8Runtime = null
    }

    private fun shutdownIfNeeded() {
        // NOTE: Possible Invalid thread access if using RxHelper runAsync
        // NOTE: Shutdown should run on the same thread that created V8 engine.
        disposeRuntime()
    }

    private companion object {
        // Same as main() of yt.solver.core.js for a preprocessed player, with the solvers built once per player
        const val PREPARED_HELPERS_SCRIPT = """
        globalThis.__tubioSolve = function(requests) {
          const solvers = globalThis.__tubioSolvers;
          return {
            type: 'result',
            responses: requests.map(function(input) {
              if (input.type !== 'n' && input.type !== 'sig') {
                return { type: 'error', error: 'Unknown request type: ' + input.type };
              }
              const solver = solvers && solvers[input.type];
              if (!solver) {
                return { type: 'error', error: 'Failed to extract ' + input.type + ' function' };
              }
              try {
                const data = {};
                input.challenges.forEach(function(challenge) { data[challenge] = solver(challenge); });
                return { type: 'result', data: data };
              } catch (error) {
                return { type: 'error', error: error instanceof Error ? error.message + '\n' + error.stack : '' + error };
              }
            })
          };
        };
        """

        const val PREPARED_LOAD_SCRIPT = """
        globalThis.__tubioSolvers = null;
        (function() {
          const result = { n: null, sig: null };
          Function('_result', globalThis.__tubioPlayerCode)(result);
          globalThis.__tubioSolvers = result;
        })();
        globalThis.__tubioPlayerCode = undefined;
        """
    }
}
