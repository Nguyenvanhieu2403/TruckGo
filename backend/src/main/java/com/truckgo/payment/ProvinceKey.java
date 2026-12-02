package com.truckgo.payment;

import java.text.Normalizer;
import java.util.Locale;

/** "Thành phố Hồ Chí Minh", "TP. HCM"… → "ho chi minh"; "Tỉnh Bắc Ninh" → "bac ninh". Null/blank → null. */
public final class ProvinceKey {
    private ProvinceKey() { }

    public static String of(String province) {
        if (province == null || province.isBlank()) return null;
        String s = Normalizer.normalize(province, Normalizer.Form.NFD).replaceAll("\\p{M}", "").replace('đ', 'd').replace('Đ', 'D')
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
        s = s.replaceFirst("^(thanh pho|tp|tinh)\\s+", "");
        if (s.equals("hcm") || s.equals("tphcm") || s.equals("sai gon")) s = "ho chi minh";
        if (s.equals("hn")) s = "ha noi";
        return s.isEmpty() ? null : s;
    }
}
