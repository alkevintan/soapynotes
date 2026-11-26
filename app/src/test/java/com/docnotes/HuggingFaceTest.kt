package com.docnotes

import com.docnotes.models.HfFile
import com.docnotes.models.ModelKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HuggingFaceTest {
    @Test fun blobLink() {
        val f = HfFile.parse("https://huggingface.co/Qwen/Qwen3-1.7B-GGUF/blob/main/Qwen3-1.7B-Q8_0.gguf")!!
        assertEquals("Qwen/Qwen3-1.7B-GGUF", f.repo)
        assertEquals("https://huggingface.co/Qwen/Qwen3-1.7B-GGUF/resolve/main/Qwen3-1.7B-Q8_0.gguf", f.resolveUrl)
        assertEquals(ModelKind.WRITER, f.kind)
    }
    @Test fun resolveLinkWithQueryAndSubfolder() {
        val f = HfFile.parse(" https://hf.co/org/repo/resolve/abc123/sub/dir/ggml-tiny.bin?download=true ")!!
        assertEquals("sub/dir/ggml-tiny.bin", f.path)
        assertEquals("abc123", f.revision)
        assertEquals(ModelKind.SPEECH, f.kind)
    }
    @Test fun rejectsRepoPageAndOtherHosts() {
        assertNull(HfFile.parse("https://huggingface.co/Qwen/Qwen3-1.7B-GGUF"))
        assertNull(HfFile.parse("https://huggingface.co/Qwen/Qwen3-1.7B-GGUF/tree/main"))
        assertNull(HfFile.parse("https://evil.example/Qwen/x/blob/main/a.gguf"))
        assertNull(HfFile.parse("https://huggingface.co/a/b/blob/main/../x.gguf"))
    }
    @Test fun unsupportedExtension() = assertNull(HfFile.parse("https://huggingface.co/a/b/blob/main/model.safetensors")!!.kind)
}
