package com.spindle.vinyl.lyrics

import java.text.Normalizer

/**
 *  Text normalisation and similarity for matching a playing track against search results.
 *  Pure Kotlin (no Android types) so it is unit-tested on the JVM.
 */
internal object TextMatch {

    /** NFKC (full-width → half-width, compatibility forms), trimmed, with runs of whitespace collapsed. */
    fun nfkc(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFKC).replace(WHITESPACE, " ").trim()

    /**
     *  A comparison key: NFKC, lower case, Latin accents removed, common traditional Chinese
     *  characters folded to simplified, and everything except letters and digits dropped.
     *  "Beyoncé - Halo!" → "beyoncehalo", "陳奕迅" → "陈奕迅".
     */
    fun compact(s: String): String {
        if (s.isEmpty()) return s
        val n = Normalizer.normalize(nfkc(s).lowercase(), Normalizer.Form.NFD)
        val sb = StringBuilder(n.length)
        for (ch in n) {
            //Only the generic combining diacritics: kana voicing marks (U+3099/U+309A) must stay
            if (ch in '̀'..'ͯ') continue
            if (!Character.isLetterOrDigit(ch) && ch != '゙' && ch != '゚') continue
            sb.append(T2S[ch] ?: ch)
        }
        return Normalizer.normalize(sb, Normalizer.Form.NFC)
    }

    /** Han, kana or hangul anywhere in [s]. */
    fun hasCjk(s: String): Boolean = s.any { ch ->
        val b = Character.UnicodeBlock.of(ch)
        b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
            b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A ||
            b == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS ||
            b == Character.UnicodeBlock.HIRAGANA ||
            b == Character.UnicodeBlock.KATAKANA ||
            b == Character.UnicodeBlock.HANGUL_SYLLABLES
    }

    /**
     *  0..1 similarity of two already-[compact]ed names: one inside the other ("陈奕迅" in
     *  "陈奕迅easonchan") is strong, but less so the more extra text there is. For titles, where
     *  that would make "Love" the same as "Lovers", see [Matcher.titleSimilarity].
     */
    fun similarity(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        val (short, long) = if (a.length <= b.length) a to b else b to a
        val contains = if (long.contains(short)) containment(short, long) else 0.0
        return maxOf(dice(a, b), contains)
    }

    /** The score of [short] found inside [long] (both [compact]ed): 0.7, up to 1 as the extra text shrinks */
    fun containment(short: String, long: String): Double = 0.7 + 0.3 * short.length / long.length

    /**
     *  [part]'s words appear together, whole, in [whole] ("Lose Yourself" in "Lose Yourself to
     *  Dance", not "Love" in "Lovers"). Han and kana aren't split into words, so a [part] in those
     *  scripts only needs to occur in [whole].
     */
    fun containsWords(whole: String, part: String): Boolean {
        if (hasCjk(part)) return compact(whole).contains(compact(part))
        val w = words(whole)
        val p = words(part)
        if (p.isEmpty() || p.size > w.size) return false
        return (0..w.size - p.size).any { i -> p.indices.all { w[i + it] == p[it] } }
    }

    private fun words(s: String): List<String> = nfkc(s).split(NON_WORD).map(::compact).filter { it.isNotEmpty() }

    /** Sørensen–Dice over character bigrams (single characters for one-character strings). */
    fun dice(a: String, b: String): Double {
        if (a.length < 2 || b.length < 2) return if (a == b) 1.0 else 0.0
        val grams = HashMap<String, Int>()
        for (i in 0 until a.length - 1) grams.merge(a.substring(i, i + 2), 1, Int::plus)
        var hits = 0
        for (i in 0 until b.length - 1) {
            val g = b.substring(i, i + 2)
            val c = grams[g] ?: 0
            if (c > 0) {
                hits++
                grams[g] = c - 1
            }
        }
        return 2.0 * hits / (a.length - 1 + b.length - 1)
    }

    /** Best similarity between any of the track's artists and any of the candidate's. */
    fun artistSimilarity(trackArtists: List<String>, candidateArtists: List<String>): Double {
        val t = trackArtists.map(::compact).filter { it.isNotEmpty() }
        val c = candidateArtists.map(::compact).filter { it.isNotEmpty() }
        if (t.isEmpty() || c.isEmpty()) return 0.0
        var best = 0.0
        for (x in t) for (y in c) best = maxOf(best, similarity(x, y))
        //All names joined: "陈奕迅 Eason Chan" vs ["陈奕迅"], "Daoko × 米津玄師" vs ["Daoko", "米津玄師"]
        best = maxOf(best, similarity(t.joinToString(""), c.joinToString("")))
        return best
    }

    private val WHITESPACE = Regex("\\s+")
    private val NON_WORD = Regex("[^\\p{L}\\p{N}\\p{M}]+")

    /**
     *  Traditional → simplified for characters common in song titles and artist names. Deliberately
     *  small (not a full converter): it only has to make 陳奕迅 and 陈奕迅 compare equal.
     */
    private val T2S: Map<Char, Char> = run {
        val pairs = "陳陈東东張张劉刘楊杨黃黄趙赵吳吴鄭郑孫孙馬马許许鄧邓馮冯蕭萧蔣蒋韓韩羅罗葉叶" +
            "蘇苏盧卢傑杰倫伦華华偉伟國国聽听說说話话愛爱戀恋憶忆夢梦淚泪們们這这個个來来時时" +
            "見见過过還还會会後后從从無无與与對对開开關关長长門门問问間间聞闻風风飛飞雲云電电" +
            "書书車车東东號号網网經经紅红綠绿藍蓝顏颜學学樂乐歡欢樣样氣气爾尔寫写邊边讓让認认" +
            "識识記记謝谢讀读誰谁請请語语論论調调諾诺訴诉該该證证錯错鐘钟錢钱鏡镜銀银鐵铁陽阳" +
            "陰阴隊队際际隨随險险難难離离靈灵頭头題题願愿顧顾類类飄飘飯饭館馆驚惊體体魚鱼鳥鸟" +
            "麗丽點点黨党齊齐龍龙歲岁歸归單单嚴严員员圓圆團团圖图壞坏聲声處处備备復复夠够奪夺" +
            "奮奋婦妇媽妈孫孙寧宁實实寶宝將将專专尋寻導导屆届屬属島岛帶带幫帮幾几廣广彈弹彎弯" +
            "徑径徹彻總总惡恶慣惯應应懷怀戰战戲戏擁拥擇择換换搖摇數数斷断晝昼曉晓暫暂曆历術术" +
            "機机殺杀氣气決决沒没淺浅溫温滅灭漢汉濕湿燈灯燒烧燦灿營营爭争牆墙獨独獵猎現现瑪玛" +
            "產产畫画當当癡痴發发盡尽睜睁礎础禮礼離离種种積积穩稳窮穷競竞筆笔築筑節节範范簡简" +
            "糾纠紀纪約约純纯紙纸級级細细終终組组結结給给絕绝絲丝綁绑維维緣缘線线練练縱纵總总" +
            "織织繞绕繼继續续缺缺罵骂羨羡習习聖圣聯联職职聽听脫脱腦脑臉脸興兴舊旧艱艰藝艺蘭兰" +
            "虛虚號号蟲虫衛卫裝装複复覺觉觀观視视親亲覽览訂订計计討讨訓训記记設设許许評评詞词" +
            "試试詩诗誠诚誤误說说課课談谈謊谎講讲譜谱貓猫貝贝負负貨货貴贵買买費费賞赏賣卖質质" +
            "購购贏赢趕赶跡迹踐践軌轨軟软輕轻載载較较輝辉輪轮輸输轉转辦办邊边遠远適适遲迟選选" +
            "遺遗還还鄉乡醜丑醫医針针鈴铃銷销鋼钢錄录鍵键鎖锁長长閃闪閉闭閣阁闊阔闖闯陣阵陸陆" +
            "隱隐雖虽雙双雞鸡雜杂靜静響响頁页順顺須须預预領领頻频顆颗顯显飲饮餘余騎骑騙骗驗验" +
            "髮发鬥斗鬧闹魂魂鳳凤鴉鸦鶴鹤麥麦黑黑默默齒齿鍾钟傷伤舊旧穌稣紛纷嗎吗麼么妳你祢你" +
            "獻献憂忧懸悬戶户撐撑擊击擔担據据攜携敗败敵敌斬斩於于煙烟熱热爺爷牽牵猶犹玻玻瑣琐" +
            "盤盘瞭了礙碍禱祷窗窗紋纹絢绚綻绽緊紧縛缚聰聪腳脚臨临蓋盖薩萨藏藏處处蝴蝴衝冲補补" +
            "襯衬誕诞諒谅謎谜變变豐丰貪贪賴赖贈赠躍跃轟轰辭辞週周違违遙遥鄰邻釋释鐘钟門门閒闲" +
            "陰阴雪雪電电霧雾靚靓韻韵頂顶頌颂饒饶馳驰駕驾騰腾驅驱髒脏鬱郁鹹咸麵面黴霉齡龄師师"
        val m = HashMap<Char, Char>(pairs.length)
        var i = 0
        while (i + 1 < pairs.length) {
            if (pairs[i] != pairs[i + 1]) m[pairs[i]] = pairs[i + 1]
            i += 2
        }
        m
    }
}
