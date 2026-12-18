package org.opentranscribe.api;

import org.opentranscribe.api.TranscriptionModel;

parcelable TranscriberCapabilities {
    int contractVersion;
    @nullable String engineId;
    @nullable String engineVersion;
    @nullable String[] supportedLanguages;
    boolean autoDetectLanguage;
    boolean cancellable;
    boolean modelReady;
    boolean streaming;
    @nullable String modelName;
    @nullable TranscriptionModel[] models;
    @nullable String defaultModelId;
    @nullable String[] allSupportedLanguages;
}
