package com.example.macrolock

import android.graphics.Bitmap
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

object Gemini {
    // ----- 화면에 보여줄 내용 설정 -----
    private const val SHOW_READ = false     // true면 'AI가 읽은 문제'를 함께 보여줌
    private const val SHOW_TOKENS = false   // true면 사용 토큰을 함께 보여줌
    private const val MAX_CHARS = 140       // 답 전체 최대 글자 수

    private val SOLVERS = listOf("openai/gpt-oss-120b", "openai/gpt-oss-20b")

    private const val READ_PROMPT =
        "이미지에 있는 문제를 수식까지 포함해 글자 그대로 정확하게 옮겨 적어줘. " +
        "풀지는 말고 문제 문장, 조건, 보기만 적어줘. 서식 없이 일반 텍스트로."

    private const val SOLVE_PROMPT =
        "다음 문제를 풀어줘. 아래 형식으로만, 딱 두 줄로 답해.\n" +
        "정답: (단답. 숫자·보기번호·단어만)\n" +
        "해설: (핵심 이유 한 문장, 40자 이내)\n" +
        "인사·서식·그 밖의 설명은 쓰지 마.\n\n문제:\n"

    private const val LOOK_PROMPT =
        "이 화면에 보이는 것이 무엇인지 아래 형식으로만, 딱 두 줄로 답해.\n" +
        "요약: (한 줄, 25자 이내)\n" +
        "해설: (한 문장, 40자 이내)\n" +
        "인사·서식·그 밖의 설명은 쓰지 마."

    private class Out(val text: String, val finish: String, val tokens: Int)

    private fun post(body: JSONObject, key: String): Pair<Int, String> {
        val c = URL("https://api.groq.com/openai/v1/chat/completions")
            .openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 15000
        c.readTimeout = 90000
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("Authorization", "Bearer $key")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        return Pair(code, text)
    }

    private fun imageUrl(bmp: Bitmap): String {
        val maxSide = 2048
        val scale = maxSide.toFloat() / maxOf(bmp.width, bmp.height)
        val b = if (scale < 1f)
            Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
        else bmp
        val bos = ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.JPEG, 90, bos)
        return "data:image/jpeg;base64," + Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
    }

    private fun vision(url: String, text: String, key: String, model: String): Pair<Int, String> {
        val content = JSONArray()
            .put(JSONObject().put("type", "text").put("text", text))
            .put(JSONObject().put("type", "image_url")
                .put("image_url", JSONObject().put("url", url)))
        val body = JSONObject()
            .put("model", model)
            .put("messages", JSONArray().put(
                JSONObject().put("role", "user").put("content", content)))
        val lean = model.contains("qwen3")
        if (lean) body.put("reasoning_effort", "none")
        var r = post(body, key)
        if (r.first == 400 && lean && r.second.contains("reasoning")) {
            body.remove("reasoning_effort")
            r = post(body, key)
        }
        return r
    }

    private fun errMsg(code: Int, text: String): String {
        val msg = try { JSONObject(text).getJSONObject("error").getString("message") } catch (_: Exception) { text.take(200) }
        val hint = when {
            code == 401 -> "API 키를 확인하세요."
            code == 400 || code == 404 -> "모델 이름이 없거나 종료되었을 수 있습니다. 앱에서 모델 이름을 확인하세요."
            code == 413 -> "한 번에 보내는 토큰이 한도를 넘었습니다. 1분 뒤 다시 시도하세요."
            code == 429 && (msg.contains("per day") || msg.contains("TPD")) ->
                "오늘 사용량을 모두 썼습니다. 안내된 시간 뒤에 다시 사용할 수 있습니다."
            code == 429 -> "분당 한도를 넘었습니다. 1분 뒤 다시 시도하세요."
            else -> ""
        }
        return "오류 $code\n$hint\n$msg"
    }

    private fun readOut(text: String): Out {
        val root = JSONObject(text)
        val ch = root.getJSONArray("choices").getJSONObject(0)
        val c = ch.getJSONObject("message").optString("content")
            .replace(Regex("(?s)<think>.*?</think>"), "")
            .trim()
        val used = root.optJSONObject("usage")?.optInt("total_tokens", 0) ?: 0
        return Out(clean(c), ch.optString("finish_reason"), used)
    }

    /** 빈 줄을 없애고 3줄·MAX_CHARS 글자로 제한 */
    private fun tidy(s: String): String {
        var t = s.lines().map { it.trim() }.filter { it.isNotEmpty() }.take(3).joinToString("\n")
        if (t.length > MAX_CHARS) t = t.take(MAX_CHARS - 1).trimEnd() + "…"
        return t
    }

    fun ask(bmp: Bitmap, prompt: String, key: String, model: String, search: Boolean): String {
        val url = imageUrl(bmp)
        return if (search) lookup(url, key, model) else solve(url, key, model)
    }

    private fun lookup(url: String, key: String, model: String): String {
        val (code, text) = vision(url, LOOK_PROMPT, key, model)
        if (code !in 200..299) return errMsg(code, text)
        return try {
            val o = readOut(text)
            if (o.text.isEmpty()) return "응답이 비어 있습니다"
            var res = tidy(o.text)
            if (o.finish == "length") res += " (잘림)"
            if (SHOW_TOKENS && o.tokens > 0) res += "\n[토큰 ${o.tokens}]"
            res
        } catch (e: Exception) {
            "응답을 읽지 못했습니다"
        }
    }

    private fun solve(url: String, key: String, model: String): String {
        val (c1, t1) = vision(url, READ_PROMPT, key, model)
        if (c1 !in 200..299) return errMsg(c1, t1)
        val r1 = try { readOut(t1) } catch (e: Exception) { return "문제를 읽지 못했습니다" }
        if (r1.text.isBlank()) return "문제를 읽지 못했습니다. 화면을 확인하고 다시 시도하세요."
        val head = if (SHOW_READ) "[읽은 문제]\n${r1.text}\n\n" else ""

        var lastErr = ""
        for (m in SOLVERS) {
            val body = JSONObject()
                .put("model", m)
                .put("messages", JSONArray().put(
                    JSONObject().put("role", "user").put("content", SOLVE_PROMPT + r1.text)))
                .put("reasoning_effort", "medium")
                .put("max_completion_tokens", 5000)
            val (c2, t2) = post(body, key)
            if (c2 in 200..299) {
                val r2 = try { readOut(t2) } catch (e: Exception) {
                    lastErr = "풀이를 읽지 못했습니다"
                    continue
                }
                var res = when {
                    r2.text.isNotEmpty() -> tidy(r2.text)
                    r2.finish == "length" -> "생각이 길어져 잘렸습니다. 다시 눌러보세요."
                    else -> "풀이가 비어 있습니다. 다시 눌러보세요."
                }
                if (SHOW_TOKENS) res += "\n[토큰 ${r1.tokens + r2.tokens}]"
                return head + res
            }
            lastErr = errMsg(c2, t2)
            if (c2 != 429 && c2 != 413) break
        }
        return head + lastErr
    }

    private fun clean(s: String) = s
        .replace("**", "")
        .replace("### ", "")
        .replace("## ", "")
        .replace(Regex("(?m)^(\\s*)\\* "), "\$1• ")
}
