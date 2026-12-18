package org.scrib.transcriber

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import org.opentranscribe.api.ErrorType
import org.opentranscribe.api.ITranscriptionCallback
import org.opentranscribe.api.ITranscriptionService
import org.opentranscribe.api.ITranscriptionSession
import org.opentranscribe.api.ITranscriptionStream
import org.opentranscribe.api.StreamRequest
import org.opentranscribe.api.TranscriberCapabilities
import org.opentranscribe.api.TranscriptionRequest
import java.util.Collections
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class TranscriptionService : Service() {

    private val executor: ExecutorService = Executors.newSingleThreadExecutor()

    // Streams run on their own threads, so they need cancelling by hand when the service goes away.
    private val streams = Collections.synchronizedSet(mutableSetOf<AudioStream>())

    private fun resolve(id: String?): Pair<TranscriptionEngine, SelectedModel?> {
        val app = applicationContext
        // An explicit local ID must never fall back to a network endpoint.
        val remote = EndpointPlugins.plugin
        if (id == null && remote != null && (!BuildConfig.LOCAL_MODELS || remote.isActive(app))) {
            return remote.engine(app) to null
        }
        if (!BuildConfig.LOCAL_MODELS) throw ModelNotAvailableException()
        val local = LocalModelsPlugins.plugin
        val selection = ModelInventory.installed(app, readLanguages = false).resolve(id)
        val engine = if (selection.sherpaId != null) {
            SherpaPlugins.plugin?.engine(app)
        } else {
            local?.engineFor(app, selection.model.id == TinyAsrAssets.catalogEntry.id)
        }
        return (engine ?: throw ModelNotAvailableException()) to selection
    }

    private fun runFile(
        audio: ParcelFileDescriptor, request: TranscriptionRequest?,
        callback: ITranscriptionCallback, cancellation: CancellationToken
    ) {
        val start = SystemClock.elapsedRealtime()
        try {
            if (cancellation.isCancelled) throw CancelledException()
            val (engine, selection) = resolve(request?.modelId)
            val range = request.rangeOrNull()
            var metrics = TranscriptionMetrics()
            val segments = engine.transcribeToSegments(
                audio, request?.languageHint, cancellation,
                onPartial = { runCatching { callback.onTranscriptionProgress(it) } },
                onMetrics = { metrics = it },
                range = range,
                selection = selection
            ).filterOverlapping(range)
            if (cancellation.isCancelled) throw CancelledException()
            val text = segments.format(TranscriptFormat.TXT)
            val stats = metrics.stats(selection, SystemClock.elapsedRealtime() - start, segments.count { it.text.isNotBlank() })
            callback.emitSegments(segments)
            callback.emitStats(stats)
            callback.onTranscriptionResult(text)
        } catch (e: CancelledException) {
            callback.onTranscriptionError(transcriptionError(ErrorType.CANCELLED))
        } catch (e: ModelNotAvailableException) {
            callback.onTranscriptionError(transcriptionError(ErrorType.MODEL_NOT_AVAILABLE))
        } catch (e: DecodeException) {
            callback.onTranscriptionError(transcriptionError(ErrorType.DECODE_FAILED, e.message))
        } catch (e: Throwable) {
            callback.onTranscriptionError(transcriptionError(ErrorType.UNEXPECTED, e.message))
        } finally {
            runCatching { audio.close() }
        }
    }

    private val binder = object : ITranscriptionService.Stub() {

        override fun getCapabilities(): TranscriberCapabilities =
            TranscriptionEngine.get(applicationContext).capabilities().also {
                if (BuildConfig.LOCAL_MODELS) ModelInventory.installed(applicationContext, readLanguages = true).publish(it)
            }

        override fun transcribe(
            audio: ParcelFileDescriptor?,
            request: TranscriptionRequest?,
            callback: ITranscriptionCallback?
        ): ITranscriptionSession? {
            if (callback == null || audio == null) {
                try {
                    audio?.close()
                } catch (ignore: Exception) {
                }
                return null
            }
            if (BenchmarkBatchGate.isActive) {
                try {
                    audio.close()
                } catch (ignore: Exception) {
                }
                return null
            }
            val cancellation = CancellationToken()
            executor.execute {
                runFile(audio, request, callback, cancellation)
            }
            return object : ITranscriptionSession.Stub() {
                override fun cancel() {
                    cancellation.cancel()
                }
            }
        }

        override fun openStream(
            request: StreamRequest?,
            callback: ITranscriptionCallback?
        ): ITranscriptionStream? {
            if (callback == null || BenchmarkBatchGate.isActive) {
                return null
            }
            val stream = try {
                val (engine, selection) = resolve(request?.modelId)
                engine.openStream(request, callback, selection).also { it.selection = selection }
            } catch (e: ModelNotAvailableException) {
                callback.onTranscriptionError(transcriptionError(ErrorType.MODEL_NOT_AVAILABLE))
                return null
            }
            streams.add(stream)
            stream.start { streams.remove(stream) }
            return object : ITranscriptionStream.Stub() {
                override fun write(pcm: ByteArray?, length: Int) {
                    if (pcm != null) {
                        stream.write(pcm, length)
                    }
                }

                override fun endOfStream() {
                    stream.endOfStream()
                }

                override fun cancel() {
                    stream.cancel()
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        synchronized(streams) {
            streams.forEach { it.cancel() }
            streams.clear()
        }
        executor.shutdownNow()
        super.onDestroy()
    }
}
