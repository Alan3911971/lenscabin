package com.lenscabin.merchant.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 会员「该联系谁」分层（2026-11-30）
 *
 * <p><b>为什么要独立成 Service</b>：会员触达页和首页简报都要说「今天该联系几个人」。
 * 两边各算一遍就会出现「简报说 9 位、点进去只有 8 位」这种互相打架的数字，
 * 所以分层口径只在这个类里实现一次，谁要数就问它。</p>
 *
 * <p><b>分层口径（互斥，按优先级落到第一层，命中即止）</b>
 * <ol>
 *   <li>{@code REPURCHASE_DUE} 该换镜了：有过成交、最后一次配镜 ≥ 365 天</li>
 *   <li>{@code HIGH_VALUE} 重要客户很久没来：累计消费 ≥ 2000 元、≥ 120 天没动静</li>
 *   <li>{@code SLEEP_180} 半年没来了：最近接触 ≥ 180 天</li>
 *   <li>{@code NEW_NO_REPEAT} 买过一次就没再来：只成交 1 单、首单 45-180 天前、且 ≥ 45 天没接触</li>
 *   <li>{@code TRIED_NOT_BOUGHT} 来过没买：0 成交、最近到店 ≥ 30 天</li>
 * </ol>
 *
 * <p><b>「最近接触」怎么算</b>：最后一次成交、最后一次到店、最后一次回访联系（{@code last_touch_at}）
 * 三者取<b>最近</b>的那个（天数最小）。所以店主标记「联系了」之后，这个人当天就掉出名单，
 * 不会第二天又被推一遍。没有意义的更大天数绝不能被当成「最近」。</p>
 *
 * <p><b>成交口径</b>：PAID / PENDING_PROCESS / PROCESSING / SHIPPED / COMPLETED，与经营简报、
 * 经营诊断同源，不另立第二套。</p>
 *
 * <p><b>隐私</b>：手机号只给前 3 后 4。</p>
 */
@Service
public class MemberTouchService {

    /** 与简报/诊断同源的成交状态集合 */
    private static final String DEAL_STATUS = "'PAID','PENDING_PROCESS','PROCESSING','SHIPPED','COMPLETED'";

    /** 分层顺序，同时也是页面展示顺序 */
    public static final String[] SEG_KEYS = {
            "REPURCHASE_DUE", "HIGH_VALUE", "SLEEP_180", "NEW_NO_REPEAT", "TRIED_NOT_BOUGHT"
    };

    private final JdbcTemplate jdbc;

    public MemberTouchService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ==================== 对外 ====================

    /** 需要联系的会员总数（各层人数之和）；简报与首页提示都用这个数 */
    public int dueCount(Long storeId) {
        int n = 0;
        for (List<Map<String, Object>> list : buckets(storeId).values()) {
            n += list.size();
        }
        return n;
    }

    /** 分好层的会员；每层按「多久没来」从久到近排序，最多请看 sample 上限由调用方决定 */
    public Map<String, List<Map<String, Object>>> buckets(Long storeId) {
        return bucket(rows(storeId));
    }

    public List<Map<String, Object>> rows(Long storeId) {
        String sql = "SELECT m.id AS mid, IFNULL(m.name,'') AS nm, IFNULL(m.phone,'') AS ph, "
                + "IFNULL(m.member_level,'') AS lv, m.last_visit_at AS lv_at, m.created_at AS join_at, m.last_touch_at AS touch_at, "
                + "COUNT(o.id) AS cnt, IFNULL(SUM(o.total_amount),0) AS amt, "
                + "MAX(o.created_at) AS last_order, MIN(o.created_at) AS first_order "
                + "FROM lc_store_member m "
                + "LEFT JOIN lc_spectacle_order o ON o.member_id = m.id AND o.store_id = m.store_id "
                + "  AND o.status IN (" + DEAL_STATUS + ") "
                + "WHERE m.store_id = ? AND (m.status IS NULL OR m.status <> 'DELETED') "
                + "GROUP BY m.id, m.name, m.phone, m.member_level, m.last_visit_at, m.created_at, m.last_touch_at";

        List<Map<String, Object>> raw = jdbc.queryForList(sql, storeId);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> x : raw) {
            int cnt = intOf(x.get("cnt"));
            int dLastOrder = dayOf(x.get("last_order"));
            int dVisit = dayOf(x.get("lv_at"));
            int dFirst = dayOf(x.get("first_order"));
            int dTouch = dayOf(x.get("touch_at"));
            int dContact = minContact(dLastOrder, dVisit, dTouch);

            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", x.get("mid"));
            m.put("name", displayName(str(x.get("nm"))));
            m.put("phone", maskPhone(str(x.get("ph"))));
            m.put("level", levelZh(str(x.get("lv"))));
            m.put("orderCount", cnt);
            m.put("amount", money(x.get("amt")));
            m.put("daysSinceOrder", dLastOrder);
            m.put("daysSinceVisit", dVisit);
            m.put("daysSinceContact", dContact);
            m.put("lastOrderAt", dateText(x.get("last_order")));
            m.put("lastTouchAt", dateText(x.get("touch_at")));
            m.put("_cnt", cnt);
            m.put("_amt", dec(x.get("amt")));
            m.put("_dLastOrder", dLastOrder);
            m.put("_dFirst", dFirst);
            m.put("_dContact", dContact);
            m.put("_hasContact", dLastOrder >= 0 || dVisit >= 0 || dTouch >= 0);
            out.add(m);
        }
        out.sort((a, b) -> Integer.compare(intOf(b.get("_dContact")), intOf(a.get("_dContact"))));
        return out;
    }

    /** 互斥分桶：一个人只落进第一优先命中的层；返回的 map 已去掉内部下划线字段 */
    private Map<String, List<Map<String, Object>>> bucket(List<Map<String, Object>> rows) {
        Map<String, List<Map<String, Object>>> b = new LinkedHashMap<>();
        for (String k : SEG_KEYS) b.put(k, new ArrayList<>());
        for (Map<String, Object> m : rows) {
            int cnt = intOf(m.get("_cnt"));
            int dOrder = intOf(m.get("_dLastOrder"));
            int dFirst = intOf(m.get("_dFirst"));
            int dContact = intOf(m.get("_dContact"));
            BigDecimal amt = (BigDecimal) m.get("_amt");
            String key = null;
            if (cnt >= 1 && dOrder >= 365) {
                key = "REPURCHASE_DUE";
            } else if (amt != null && amt.compareTo(new BigDecimal("2000")) >= 0 && dContact >= 120) {
                key = "HIGH_VALUE";
            } else if (dContact >= 180) {
                key = "SLEEP_180";
            } else if (cnt == 1 && dFirst >= 45 && dFirst <= 180 && dContact >= 45) {
                key = "NEW_NO_REPEAT";
            } else if (cnt == 0 && dContact >= 30) {
                key = "TRIED_NOT_BOUGHT";
            }
            if (key != null) b.get(key).add(m);
        }
        for (String k : SEG_KEYS) {
            List<Map<String, Object>> list = b.get(k);
            list.sort((a, b2) -> Integer.compare(intOf(b2.get("_dContact")), intOf(a.get("_dContact"))));
            for (Map<String, Object> m : list) {
                m.remove("_cnt");
                m.remove("_amt");
                m.remove("_dLastOrder");
                m.remove("_dFirst");
                m.remove("_dContact");
                m.remove("_hasContact");
            }
        }
        return b;
    }

    // ==================== 文案 ====================

    public String titleOf(String key) {
        if ("REPURCHASE_DUE".equals(key)) return "该换镜了";
        if ("HIGH_VALUE".equals(key)) return "重要客户，很久没来";
        if ("SLEEP_180".equals(key)) return "半年没来了";
        if ("NEW_NO_REPEAT".equals(key)) return "买过一次就没再来";
        if ("TRIED_NOT_BOUGHT".equals(key)) return "来过没买";
        return key;
    }

    public String descOf(String key) {
        if ("REPURCHASE_DUE".equals(key)) return "上次配镜超过 12 个月，视力可能有变化，复查+换镜的时机";
        if ("HIGH_VALUE".equals(key)) return "累计消费 2000 元以上，120 天以上没到店，值得单独维护";
        if ("SLEEP_180".equals(key)) return "超过半年没有任何消费或到店记录，最容易流失的一批";
        if ("NEW_NO_REPEAT".equals(key)) return "只配过一次，45-180 天前，还没形成复购";
        if ("TRIED_NOT_BOUGHT".equals(key)) return "来过店里或试戴过、但一直没下单，一个月以上没再来";
        return "";
    }

    public boolean isSegKey(String k) {
        for (String s : SEG_KEYS) if (s.equals(k)) return true;
        return false;
    }

    // ==================== 统计与小工具 ====================

    public int avgDays(List<Map<String, Object>> list) {
        if (list.isEmpty()) return 0;
        long sum = 0;
        int n = 0;
        for (Map<String, Object> m : list) {
            int d = intOf(m.get("daysSinceContact"));
            if (d >= 0) {
                sum += d;
                n++;
            }
        }
        return n == 0 ? 0 : (int) (sum / n);
    }

    public String avgAmount(List<Map<String, Object>> list) {
        if (list.isEmpty()) return "0";
        BigDecimal sum = BigDecimal.ZERO;
        for (Map<String, Object> m : list) {
            try {
                sum = sum.add(new BigDecimal(str(m.get("amount"))));
            } catch (Exception ignore) {
            }
        }
        return sum.divide(new BigDecimal(list.size()), 0, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    private String displayName(String n) {
        if (n == null || n.trim().isEmpty()) return "未留名";
        String s = n.trim();
        return s.length() > 10 ? s.substring(0, 10) : s;
    }

    private String maskPhone(String p) {
        if (p == null) return "";
        String s = p.trim();
        if (s.length() < 7) return s;
        return s.substring(0, 3) + "****" + s.substring(s.length() - 4);
    }

    private String levelZh(String lv) {
        if (lv == null || lv.isEmpty()) return "普通会员";
        if ("VIP".equalsIgnoreCase(lv)) return "VIP";
        if ("GOLD".equalsIgnoreCase(lv)) return "金卡";
        if ("SILVER".equalsIgnoreCase(lv)) return "银卡";
        if ("NORMAL".equalsIgnoreCase(lv)) return "普通会员";
        return lv;
    }

    /** 最近一次接触距今天数：取所有已知时间点里最小的（最近）；全未知返回 -1 */
    private int minContact(int... days) {
        int m = -1;
        for (int d : days) {
            if (d >= 0 && (m < 0 || d < m)) m = d;
        }
        return m;
    }

    /** 距今天数；空值返回 -1（表示没有这个时间点，不按 0 处理） */
    private int dayOf(Object o) {
        LocalDateTime t = timeOf(o);
        if (t == null) return -1;
        long d = ChronoUnit.DAYS.between(t.toLocalDate(), LocalDateTime.now().toLocalDate());
        return (int) Math.max(0, d);
    }

    private LocalDateTime timeOf(Object o) {
        if (o == null) return null;
        if (o instanceof Timestamp) return ((Timestamp) o).toLocalDateTime();
        if (o instanceof LocalDateTime) return (LocalDateTime) o;
        if (o instanceof java.util.Date) return new Timestamp(((java.util.Date) o).getTime()).toLocalDateTime();
        return null;
    }

    private String dateText(Object o) {
        LocalDateTime t = timeOf(o);
        if (t == null) return "";
        return t.toLocalDate().toString();
    }

    private String money(Object o) {
        BigDecimal d = dec(o);
        return d == null ? "0" : d.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    private BigDecimal dec(Object o) {
        if (o == null) return BigDecimal.ZERO;
        if (o instanceof BigDecimal) return (BigDecimal) o;
        try {
            return new BigDecimal(String.valueOf(o));
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    private int intOf(Object o) {
        if (o == null) return 0;
        if (o instanceof Number) return ((Number) o).intValue();
        try {
            return Integer.parseInt(String.valueOf(o).trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }
}
