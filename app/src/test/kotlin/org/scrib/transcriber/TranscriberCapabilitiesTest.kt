package org.scrib.transcriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.opentranscribe.api.TranscriberCapabilities

class TranscriberCapabilitiesTest {
    @Test fun modelNameIsOptional() {
        assertNull(TranscriberCapabilities().modelName)
    }

    @Test fun sharesTheCatalogLabel() {
        assertEquals("Large v3 Turbo", ModelCatalog.publicModelName("ggml-large-v3-turbo-q8_0.bin"))
    }

    @Test fun doesNotSharePrivateOrMissingFileNames() {
        assertNull(ModelCatalog.publicModelName(null))
        assertNull(ModelCatalog.publicModelName("external:recordings.gguf"))
        assertNull(ModelCatalog.publicModelName("private.bin"))
    }
}
