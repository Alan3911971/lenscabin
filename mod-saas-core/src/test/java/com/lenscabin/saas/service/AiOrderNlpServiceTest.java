package com.lenscabin.saas.service;

import com.lenscabin.common.entity.LensProduct;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.repository.LensProductRepository;
import com.lenscabin.common.repository.MerchantProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AiOrderNlpServiceTest {

    private AiAgentService aiAgent;
    private MerchantProductRepository frameRepo;
    private LensProductRepository lensRepo;
    private AiOrderNlpService service;

    @BeforeEach
    void setUp() {
        aiAgent = mock(AiAgentService.class);
        frameRepo = mock(MerchantProductRepository.class);
        lensRepo = mock(LensProductRepository.class);
        // 默认 fallback 模式: 无 AK 即 simulate
        when(frameRepo.findByFactoryIdAndStatus(anyLong(), anyString())).thenReturn(List.of());
        when(lensRepo.findByFactoryId(anyLong())).thenReturn(List.of());
        service = new AiOrderNlpService(aiAgent, frameRepo, lensRepo);
    }

    @Test
    void parse_completePrescription_extractsAllFields() {
        String text = "张三 13800001111 半框黑TR90 防蓝光1.60 右275左275瞳距62";
        AiOrderNlpService.ParsedOrder p = service.parse(1L, text);

        assertThat(p.consumerName).isEqualTo("张三");
        assertThat(p.consumerPhone).isEqualTo("13800001111");
        assertThat(p.frameName).contains("半框").contains("黑").contains("TR90");
        assertThat(p.lensName).contains("防蓝光").contains("1.60");
        assertThat(p.sphRight).isEqualByComparingTo("-2.75");
        assertThat(p.sphLeft).isEqualByComparingTo("-2.75");
        assertThat(p.pdTotal).isEqualTo(62);
        assertThat(p.source).isEqualTo("rule");
        assertThat(p.confidence).isGreaterThanOrEqualTo(0.7);
    }

    @Test
    void parse_withAxisAndCylinder_extractsAstigmatismFields() {
        String text = "李四 13900002222 半钛 散光-0.50 轴位90 右-2.75 左-3.00 pd 64";
        AiOrderNlpService.ParsedOrder p = service.parse(1L, text);

        assertThat(p.consumerName).isEqualTo("李四");
        assertThat(p.consumerPhone).isEqualTo("13900002222");
        assertThat(p.cylRight).isEqualByComparingTo("-0.50");
        assertThat(p.axisRight).isEqualTo(90);
        assertThat(p.sphRight).isEqualByComparingTo("-2.75");
        assertThat(p.sphLeft).isEqualByComparingTo("-3.00");
        assertThat(p.pdTotal).isEqualTo(64);
    }

    @Test
    void parse_empty_returnsEmpty() {
        AiOrderNlpService.ParsedOrder p = service.parse(1L, "");
        assertThat(p.hasAnyField()).isFalse();
    }

    @Test
    void parse_withUrgentKeyword_setsUrgentFlag() {
        AiOrderNlpService.ParsedOrder p = service.parse(1L, "王五 加急 右300");
        assertThat(p.urgent).isEqualTo("URGENT");
        assertThat(p.sphRight).isEqualByComparingTo("-3.00");
    }

    @Test
    void parse_withLoyalCustomer_setsNotes() {
        AiOrderNlpService.ParsedOrder p = service.parse(1L, "老顾客 张三 右275");
        assertThat(p.notes).isEqualTo("老顾客");
    }

    @Test
    void parse_ambiguousFrameName_doesNotMisidentifyAsName() {
        // "半框" 开头 → 不是姓名
        AiOrderNlpService.ParsedOrder p = service.parse(1L, "半框黑TR90 右275");
        assertThat(p.consumerName).isNull();
        assertThat(p.frameName).contains("半框");
    }

    @Test
    void parse_validPhoneIsExtracted() {
        AiOrderNlpService.ParsedOrder p = service.parse(1L, "测试 13912345678 半框 1.60");
        assertThat(p.consumerPhone).isEqualTo("13912345678");
    }

    @Test
    void enrichFromCatalog_matchesFrameAndLensByPartialName() {
        MerchantProduct f = new MerchantProduct();
        f.setId(11L);
        f.setName("半框黑TR90轻量款");

        LensProduct l = new LensProduct();
        l.setId(22L);
        l.setName("防蓝光1.60非球面");

        when(frameRepo.findByFactoryIdAndStatus(1L, "ACTIVE")).thenReturn(List.of(f));
        when(lensRepo.findByFactoryId(1L)).thenReturn(List.of(l));

        AiOrderNlpService.ParsedOrder p = service.parse(1L, "张三 13800001111 半框黑 防蓝光1.60");
        // "半框黑" vs "半框黑TR90轻量款" → k "半框黑" contains in n "半框黑tr90轻量款" ✓
        // "防蓝光1.60" vs "防蓝光1.60非球面" → n contains k ✓
        assertThat(p.frameId).isEqualTo(11L);
        assertThat(p.lensId).isEqualTo(22L);
    }
}
