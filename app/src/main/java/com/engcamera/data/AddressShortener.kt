package com.engcamera.data

/**
 * 水印地理位置短格式（移植自旧版 com.sy.camera.widget.WatermarkView.simplifyAddress）。
 * 把一长串逆地理结果压成「雷山·XX村」「雷山·州人民医院」，最长 16 字。
 *
 * 规则（基于真实高德逆地理返回归纳）：
 *  1) 去掉国家 / 省 / 自治区 / 自治州（及民族称谓）等上级前缀；
 *  2) 取「县 / 区 / 市」作为第一段；
 *  3) 第二段取最具体的地点（乡镇之后的末端地点），清掉县级冗余、自治州简称前缀、道路名；
 *  4) 过泛的省级路退回乡镇名；县级未显式出现时从「X分局」反推县名；
 *  5) 超过 16 字截断加省略号。
 */
object AddressShortener {

    private val province = Regex("^[\\u4e00-\\u9fff]{2,10}(?:省|自治区|特别行政区)")
    private val prefecture = Regex("^([\\u4e00-\\u9fff]{2,12}自治州)")
    private val region = Regex("^[\\u4e00-\\u9fff]{2,6}(?:地区|盟)")
    private val county = Regex("^([\\u4e00-\\u9fff&&[^小社]]{1,6}(?:县|旗|区))")
    private val countyCity = Regex("^([\\u4e00-\\u9fff&&[^小社]]{1,6}市)")
    private val inferredCounty = Regex("([\\u4e00-\\u9fff]{2})分局$")
    private val town = Regex("^([\\u4e00-\\u9fff&&[^小社]]{1,8}(?:镇|乡|民族乡|街道|街道办事处))")
    private val roadPrefix = Regex("^[\\u4e00-\\u9fff]+(?:路|道|街|巷)(?=[\\u4e00-\\u9fff])")
    private val provinceRoad = Regex("^\\d*省道$")
    private val ethnicGroups = Regex(
        "(?:苗族|侗族|壮族|布依族|土家族|彝族|白族|哈尼族|傣族|傈僳族|藏族|蒙古族|回族|" +
            "维吾尔族|哈萨克族|黎族|朝鲜族|满族|瑶族|仡佬族|水族|仫佬族|毛南族|羌族|高山族|" +
            "拉祜族|佤族|纳西族|景颇族|布朗族|阿昌族|普米族|怒族|德昂族|独龙族|基诺族|" +
            "鄂温克族|鄂伦春族|达斡尔族|赫哲族|京族|塔塔尔族|俄罗斯族|乌孜别克族|柯尔克孜族|" +
            "塔吉克族|锡伯族)",
    )
    private val countySuffix = Regex("(?:县|区|市)$")
    private val countyLevelPrefix = Regex("^[\\u4e00-\\u9fff]{0,2}(?:县|区|市)")

    fun simplify(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        var s = raw.replaceFirst(Regex("^(?:中国|中华人民共和国)"), "").trim()
        if (s.isEmpty()) return ""

        // 1) 省级
        s = s.replaceFirst(province, "").trim()

        // 2) 自治州（记录简称用于清理地点里的「黔东南」前缀）
        var prefShort = ""
        val mz = prefecture.find(s)
        if (mz != null) {
            prefShort = mz.groupValues[1].replace("自治州", "").replace(ethnicGroups, "")
            s = s.substring(mz.range.last + 1).trim()
        } else {
            s = s.replaceFirst(region, "").trim()
        }

        // 3) 提取县级政区
        var c = county.find(s)?.groupValues?.get(1).orEmpty()
        var countyInferred = false
        if (c.isEmpty()) c = countyCity.find(s)?.groupValues?.get(1).orEmpty()
        if (c.isEmpty()) {
            val mf = inferredCounty.find(s)
            if (mf != null) {
                c = mf.groupValues[1] + "县"
                countyInferred = true
            }
        }
        val countyShort = c.replace(countySuffix, "")

        // 4) 县级之后的剩余部分
        var rest = s
        if (c.isNotEmpty() && !countyInferred) {
            val idx = s.indexOf(c)
            if (idx >= 0) rest = s.substring(idx + c.length).trim()
        }

        // 5) 乡镇/街道 与 末端地点
        var townName = ""
        val mt = town.find(rest)
        if (mt != null) {
            townName = mt.groupValues[1]
            rest = rest.substring(mt.range.last + 1).trim()
        }

        // 6) 末端地点清理
        var poi = rest
        if (countyShort.isNotEmpty()) {
            poi = poi.replaceFirst(Regex("^" + java.util.regex.Pattern.quote(countyShort)), "").trim()
            poi = poi.replaceFirst(countyLevelPrefix, "").trim()
        }
        if (prefShort.isNotEmpty()) {
            poi = poi.replaceFirst(Regex("^" + java.util.regex.Pattern.quote(prefShort) + "州"), "州").trim()
            poi = poi.replaceFirst(Regex("^" + java.util.regex.Pattern.quote(prefShort)), "").trim()
        }
        poi = poi.replaceFirst(roadPrefix, "").trim()
        if (countyShort.isNotEmpty()) {
            poi = poi.replaceFirst(
                Regex("^" + java.util.regex.Pattern.quote(countyShort) + "(?:县|市|分局|区)$"),
                "",
            ).trim()
        }
        if (c.endsWith("县") && poi.startsWith("州")) poi = poi.substring(1).trim()

        // 7) 第二段
        val place = when {
            poi.isNotEmpty() -> if (provinceRoad.matches(poi) && townName.isNotEmpty()) townName else poi
            townName.isNotEmpty() -> townName
            else -> rest
        }

        // 8) 「县·地点」
        val sb = StringBuilder()
        if (c.isNotEmpty()) sb.append(c)
        if (place.isNotEmpty() && place != c) {
            if (sb.isNotEmpty()) sb.append("·")
            sb.append(place)
        }
        val result = sb.toString().trim()
        if (result.isNotEmpty()) {
            return if (result.length > 16) result.take(16) + "…" else result
        }
        return if (s.length > 16) s.take(16) + "…" else s
    }
}

/** 便捷函数：精简逆地理地址，输入为空时原样返回 */
internal fun String.shortWatermarkAddress(): String = AddressShortener.simplify(this)
