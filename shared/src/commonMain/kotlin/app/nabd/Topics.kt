package app.nabd

data class Topic(val id: String, val en: String, val ar: String, val color: Long, val words: Regex)

private fun rx(en: String, ar: String) = Regex("(?<![\\p{L}\\p{N}])(?:$en)(?![\\p{L}\\p{N}])|(?:$ar)", RegexOption.IGNORE_CASE)

val TOPICS = listOf(
    Topic("ai", "AI", "ذكاء اصطناعي", 0xFFFF5A3C, rx("ai|a\\.i\\.|agi|artificial intelligence|machine learning|deep learning|neural|llms?|gpt[-\\w.]*|chatgpt|openai|anthropic|claude|gemini|deepmind|copilot|mistral|llama|deepseek|qwen|grok|xai|hugging face|agentic|ai agents?|diffusion|transformers?|chatbots?|midjourney|perplexity|sora", "ذكاء اصطناعي|الذكاء الاصطناعي|تعلم الآلة|التعلم العميق|نموذج لغوي|نماذج لغوية|شات جي بي تي|جيميناي|كلود|روبوت محادثة|أوبن إيه آي")),
    Topic("models", "Models & research", "نماذج وأبحاث", 0xFFB4532A, rx("llms?|language models?|open[- ]weights?|open[- ]source models?|benchmarks?|fine[- ]tun\\w+|reasoning models?|arxiv|rlhf|inference|multimodal|foundation models?|gpt-?\\d[\\w.]*|gemini \\d[\\w.]*|claude (?:opus|sonnet|haiku|fable)[\\w. ]*|llama[- ]?\\d\\w*|qwen\\S*|training run|embeddings?", "نموذج لغوي|نماذج لغوية|النماذج اللغوية|ورقة بحثية")),
    Topic("dev", "Dev tools", "أدوات المطورين", 0xFF2F8F6B, rx("developers?|github|gitlab|programming|coding|code|kotlin|python|rust|javascript|typescript|java|golang|react|docker|kubernetes|apis?|sdk|framework|compiler|open[- ]source|linux|database|postgres\\w*|sqlite|devops|vs ?code|cursor|terminal|webassembly", "مطورين|المطورين|برمجة|البرمجة|مفتوح المصدر|مفتوحة المصدر")),
    Topic("mobile", "Mobile", "هواتف", 0xFF2C7DA0, rx("android|ios(?: \\d+)?|iphones?|ipad\\w*|pixel(?: \\w+)?|galaxy|samsung|xiaomi|oneplus|smartphones?|phones?|app store|play store|wear ?os|foldables?|one ui", "هاتف|هواتف|الهواتف|أندرويد|اندرويد|آيفون|ايفون|سامسونج|شاومي|جالاكسي")),
    Topic("security", "Security", "أمن سيبراني", 0xFFC2344D, rx("security|cybersecurity|hack\\w*|breach\\w*|ransomware|malware|vulnerabilit\\w+|exploits?|zero[- ]day|phishing|cve-\\S+|botnet|spyware|encryption|passkeys?|leaked", "أمن سيبراني|الأمن السيبراني|اختراق|ثغرة|ثغرات|برمجيات خبيثة|فدية|تسريب بيانات")),
    Topic("chips", "Chips & hardware", "عتاد ومعالجات", 0xFF7A6A1E, rx("nvidia|amd|intel|tsmc|arm|qualcomm|chips?|chipsets?|gpus?|cpus?|semiconductors?|data ?cent(?:er|re)s?|snapdragon|ryzen|geforce|laptops?|robot\\w*|quantum", "معالج|معالجات|رقائق|الرقائق|رقاقات|الرقاقات|شرائح|إنفيديا|انفيديا|إنتل|كوالكوم|كرت شاشة|روبوت|حاسوب")),
    Topic("startups", "Startups & money", "شركات ناشئة", 0xFF4C6FBF, rx("startups?|funding|raises|raised|series [a-e]|valuation|ipo|acqui\\w+|venture|investors?|billion|seed round|y combinator", "شركة ناشئة|شركات ناشئة|تمويل|استثمار|استحواذ|مليار")),
    Topic("policy", "Policy & law", "سياسات وقوانين", 0xFF66707A, rx("lawsuits?|sues?|sued|court|judge|regulat\\w+|antitrust|eu|ftc|doj|congress|senate|copyright|ban(?:s|ned)?|privacy|gdpr|tariffs?|export controls?", "قانون|محكمة|دعوى|حظر|خصوصية|الخصوصية|تشريع|الاتحاد الأوروبي")),
)
fun topic(id: String) = TOPICS.firstOrNull { it.id == id }

fun classify(title: String, excerpt: String, sourceTopic: String?): List<String> {
    val hits = TOPICS.map { t -> t.id to (t.words.findAll(title).count() * 3 + t.words.findAll(excerpt).count()) }.filter { it.second >= 2 }
        .sortedByDescending { it.second }.map { it.first }
    return (listOfNotNull(sourceTopic) + hits).distinct().take(4)
}

fun matchesKeyword(a: Article, k: String): Boolean {
    val text = "${a.title} ${a.excerpt}"; val key = k.trim(); if (key.isEmpty()) return false
    return if (isArabic(key)) normalizeAr(text).contains(normalizeAr(key))
    else Regex("(?<![\\p{L}\\p{N}])${Regex.escape(key)}(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE).containsMatchIn(text)
}

fun normalizeAr(s: String) = s.replace(Regex("[\\u064B-\\u0652\\u0640]"), "").replace(Regex("[أإآ]"), "ا").replace('ى', 'ي').replace('ة', 'ه')
