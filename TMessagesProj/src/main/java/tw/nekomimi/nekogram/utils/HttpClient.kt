package tw.nekomimi.nekogram.utils

import okhttp3.Dns
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

// Nagram XF HttpClient (only the shared client is needed here; used by the regex filters import)
object HttpClient {

    @JvmField
    val MEDIA_TYPE_JSON: MediaType = "application/json; charset=utf-8".toMediaType()

    val instance: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    // Nagram XF: LLM requests (AI chat, model lists)
    val llmInstance: OkHttpClient by lazy {
        instance.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .addInterceptor(tw.nekomimi.nekogram.llm.LlmQuotaInterceptor.INSTANCE)
            .build()
    }

    // Nagram XF: streamed LLM answers (AI chat) and web search requests
    val llmStreamInstance: OkHttpClient by lazy {
        instance.newBuilder()
            .dns { hostname ->
                DnsFactory.lookup(hostname).ifEmpty { Dns.SYSTEM.lookup(hostname) }
            }
            .connectTimeout(1, TimeUnit.MINUTES)
            .readTimeout(5, TimeUnit.MINUTES)
            .writeTimeout(60, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .addInterceptor(tw.nekomimi.nekogram.llm.LlmQuotaInterceptor.INSTANCE)
            .build()
    }

    // Nagram XF: voice transcription requests (upload of the audio + model time)
    val transcribeInstance: OkHttpClient by lazy {
        instance.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .callTimeout(180, TimeUnit.SECONDS)
            .build()
    }
}
