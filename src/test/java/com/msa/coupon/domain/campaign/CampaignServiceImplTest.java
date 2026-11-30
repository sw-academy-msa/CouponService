package com.msa.coupon.domain.campaign;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.msa.coupon.domain.campaign.command.service.impl.CampaignServiceImpl;
import com.msa.coupon.domain.campaign.dto.request.CampaignRequest;
import com.msa.coupon.domain.campaign.entity.CouponCampaign;
import com.msa.coupon.domain.campaign.repository.CouponCampaignRepository;
import com.msa.coupon.domain.coupon.entity.CouponDefinition;
import com.msa.coupon.domain.coupon.repository.CouponDefinitionRepository;
import com.msa.coupon.domain.coupon.repository.CouponIssueHistoryRepository;
import org.junit.jupiter.api.Test;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

class CampaignServiceImplTest {
    @Test
    void replacementFlushesBeforeInsertAndLeavesIssuedCountUntouched() {
        var campaigns = mock(CouponCampaignRepository.class);
        var definitions = mock(CouponDefinitionRepository.class);
        var service = new CampaignServiceImpl(mock(CouponIssueHistoryRepository.class),
                campaigns, definitions, Clock.systemUTC());
        var definition = CouponDefinition.builder().id(UUID.randomUUID()).scope("PRODUCT")
                .status(CouponDefinition.Status.ACTIVE).build();
        var old = CouponCampaign.builder().id(UUID.randomUUID()).code("SALE_OPEN_NORMAL")
                .kind(CouponCampaign.Kind.TARGETED).status(CouponCampaign.Status.PAUSED)
                .issuedCount(3).build();
        when(definitions.findById(definition.id)).thenReturn(Optional.of(definition));
        when(campaigns.lockByCode(old.code)).thenReturn(Optional.of(old));
        when(campaigns.save(any(CouponCampaign.class))).thenAnswer(i -> i.getArgument(0));
        var result = service.create(new CampaignRequest("SALE_OPEN_NORMAL", definition.id,
                "TARGETED", "SALE_OPEN", 10, 1, Instant.now(), Instant.now().plusSeconds(60), false));
        var order = inOrder(campaigns);
        order.verify(campaigns).lockCode("coupon_campaign_create");
        order.verify(campaigns).lockByCode("SALE_OPEN_NORMAL");
        order.verify(campaigns).flush();
        order.verify(campaigns).save(any(CouponCampaign.class));
        assertThat(result.code()).isEqualTo("SALE_OPEN_NORMAL");
        assertThat(old.code).matches("OLD_[A-F0-9]{32}");
        assertThat(old.issuedCount).isEqualTo(3);
    }
}
