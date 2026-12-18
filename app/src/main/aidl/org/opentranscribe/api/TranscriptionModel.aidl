package org.opentranscribe.api;

parcelable TranscriptionModel {
    String id;
    @nullable String name;
    @nullable String[] supportedLanguages;
    boolean autoDetectLanguage;
}
