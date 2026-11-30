package com.msa.coupon.domain.campaign;

import static org.assertj.core.api.Assertions.*;

import com.msa.coupon.domain.campaign.command.service.CampaignService;
import com.msa.coupon.domain.campaign.dto.request.CampaignRequest;
import com.msa.coupon.domain.campaign.entity.CouponCampaign;
import com.msa.coupon.domain.campaign.exception.CampaignErrorCode;
import com.msa.coupon.domain.campaign.exception.CampaignException;
import com.msa.coupon.domain.campaign.repository.CouponCampaignRepository;
import com.msa.coupon.domain.coupon.entity.CouponDefinition;
import com.msa.coupon.domain.coupon.repository.CouponDefinitionRepository;
import com.msa.coupon.global.config.database.CouponDatabaseTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

@SpringBootTest
@ActiveProfiles("test")
class CampaignReplacementIntegrationTest extends CouponDatabaseTestSupport {
    @Autowired CampaignService service;
    @Autowired CouponCampaignRepository campaigns;
    @Autowired CouponDefinitionRepository definitions;
    @Autowired com.msa.coupon.domain.campaign.command.service.CampaignIssueStore issuer;
    @Autowired com.msa.coupon.domain.coupon.query.service.CouponQueryService query;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final List<UUID> definitionIds = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (var id : definitionIds) {
            jdbc.update("delete from coupon.coupon_issue_history where campaign_id in (select id from coupon.coupon_campaigns where definition_id=?)", id);
            jdbc.update("delete from coupon.coupon_issues where definition_id=?", id);
        }
        campaigns.deleteAll(campaigns.findAll().stream()
                .filter(c -> definitionIds.contains(c.definitionId)).toList());
        definitions.deleteAllById(definitionIds);
    }

    private CampaignRequest request(String kind) {
        var now = Instant.now();
        var d = definitions.saveAndFlush(CouponDefinition.builder()
                .id(UUID.randomUUID()).name("교체 테스트").discountType("AMOUNT").amount(1000L)
                .scope(kind.equals("TARGETED") ? "PRODUCT" : "ALL")
                .validityMode("RELATIVE").validMinutes(60).noticeLeadMinutes(10)
                .status(CouponDefinition.Status.ACTIVE).createdBy(UUID.randomUUID())
                .createdAt(now).updatedAt(now).build());
        definitionIds.add(d.id);
        return new CampaignRequest("T" + UUID.randomUUID().toString().replace("-", "").toUpperCase(),
                d.id, kind, "SALE_OPEN", 10, 1, now.minusSeconds(60), now.plusSeconds(3600), false);
    }

    @Test
    void pausedReplacementFlushesOldCodeAndKeepsIdentityAndStatistics() {
        var r = request("TARGETED");
        var old = service.create(r);
        service.state(old.id(), CouponCampaign.Status.PAUSED);
        var fresh = service.create(r);
        var archived = campaigns.findById(old.id()).orElseThrow();
        assertThat(fresh.id()).isNotEqualTo(old.id());
        assertThat(fresh.code()).isEqualTo(r.code());
        assertThat(archived.code).matches("[A-Z0-9_]{1,40}").isNotEqualTo(r.code());
        assertThat(archived.definitionId).isEqualTo(r.definitionId());
        assertThat(archived.status).isEqualTo(CouponCampaign.Status.PAUSED);
        assertThatThrownBy(() -> service.state(old.id(), CouponCampaign.Status.ACTIVE))
                .isInstanceOfSatisfying(CampaignException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CampaignErrorCode.CAMPAIGN_ARCHIVED));
        assertThat(service.stats(old.id())).isNotNull();
    }

    @Test
    void activeAndDraftAndNonTargetedDuplicatesAreConflicts() {
        for (var kind : List.of("TARGETED", "CLAIM", "MEMBER")) {
            var r = request(kind);
            var old = service.create(r);
            assertConflict(r);
            if (!kind.equals("TARGETED")) {
                service.state(old.id(), CouponCampaign.Status.ACTIVE);
            } else {
                var entity = campaigns.findById(old.id()).orElseThrow();
                entity.status = CouponCampaign.Status.ACTIVE;
                campaigns.saveAndFlush(entity);
            }
            assertConflict(r);
            service.state(old.id(), CouponCampaign.Status.PAUSED);
            if (!kind.equals("TARGETED")) assertConflict(r);
        }
    }

    private void assertConflict(CampaignRequest r) {
        assertThatThrownBy(() -> service.create(r)).isInstanceOfSatisfying(CampaignException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(CampaignErrorCode.CAMPAIGN_CODE_IN_USE));
    }

    @Test
    void retiredDefinitionCannotActivate() {
        var r = request("CLAIM");
        var c = service.create(r);
        var d = definitions.findById(r.definitionId()).orElseThrow();
        d.status = CouponDefinition.Status.RETIRED;
        definitions.saveAndFlush(d);
        assertThatThrownBy(() -> service.state(c.id(), CouponCampaign.Status.ACTIVE))
                .isInstanceOfSatisfying(CampaignException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CampaignErrorCode.CAMPAIGN_DEFINITION_RETIRED));
    }

    @Test
    void issuedCouponAndHistoryRemainQueryableAfterReplacement() {
        var r = request("TARGETED");
        var old = service.create(r);
        var entity = campaigns.findById(old.id()).orElseThrow();
        entity.status = CouponCampaign.Status.ACTIVE;
        campaigns.saveAndFlush(entity);
        var account = UUID.randomUUID();
        var product = UUID.randomUUID();
        var issued = issuer.issue(r.code(), account, "subject", "TARGET", UUID.randomUUID().toString(), product, null);
        service.state(old.id(), CouponCampaign.Status.PAUSED);
        var fresh = service.create(r);
        assertThat(query.mine(account, "AVAILABLE", 0, 20)).extracting(i -> i.issueId())
                .contains(issued.coupon().issueId());
        assertThat(jdbc.queryForObject("select campaign_id from coupon.coupon_issues where id=?", UUID.class, issued.coupon().issueId()))
                .isEqualTo(old.id());
        assertThat(jdbc.queryForObject("select count(*) from coupon.coupon_issue_history where campaign_id=?", Integer.class, old.id())).isEqualTo(1);
        entity = campaigns.findById(fresh.id()).orElseThrow();
        entity.status = CouponCampaign.Status.ACTIVE;
        campaigns.saveAndFlush(entity);
        var repeated = issuer.issue(r.code(), account, "subject", "TARGET", UUID.randomUUID().toString(), product, null);
        assertThat(repeated.created()).isTrue();
        assertThat(repeated.coupon().issueId()).isNotEqualTo(issued.coupon().issueId());
        assertThat(campaigns.findById(old.id()).orElseThrow().issuedCount).isEqualTo(1);
    }

    @Test
    void concurrentReplacementsAndFirstCreationsHaveOneWinner() throws Exception {
        for (boolean replace : List.of(false, true)) {
            var r = request("TARGETED");
            if (replace) service.state(service.create(r).id(), CouponCampaign.Status.PAUSED);
            var ready = new CountDownLatch(2);
            var go = new CountDownLatch(1);
            try (var pool = Executors.newFixedThreadPool(2)) {
                Callable<String> call = () -> {
                    ready.countDown();
                    go.await();
                    try {
                        service.create(r);
                        return "created";
                    } catch (CampaignException e) {
                        return e.getErrorCode().code();
                    }
                };
                var a = pool.submit(call);
                var b = pool.submit(call);
                try {
                    assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
                    go.countDown();
                    assertThat(List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS)))
                            .containsExactlyInAnyOrder("created", "CAMPAIGN_CODE_IN_USE");
                } finally {
                    go.countDown();
                    pool.shutdownNow();
                }
            }
        }
    }
}
