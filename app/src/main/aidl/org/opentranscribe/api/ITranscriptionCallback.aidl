package org.opentranscribe.api;

import org.opentranscribe.api.TranscriptionError;
import org.opentranscribe.api.TranscriptionStats;

oneway interface ITranscriptionCallback {
    void onTranscriptionProgress(String text);
    void onTranscriptionResult(String text);
    void onTranscriptionSegment(long startMs, long endMs, String text);
    void onTranscriptionError(in TranscriptionError error);
    void onTranscriptionStats(in TranscriptionStats stats);
}
