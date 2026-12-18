package org.opentranscribe.api;

parcelable TranscriptionStats {
    @nullable String modelId;
    @nullable String modelName;
    long elapsedMs;
    long audioDurationMs;
    long decodeMs;
    long modelLoadMs;
    long inferenceMs;
    int segmentCount;
}
