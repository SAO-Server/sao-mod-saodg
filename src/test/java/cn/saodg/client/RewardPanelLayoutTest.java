package cn.saodg.client;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RewardPanelLayoutTest {
    @Test void allSupportedPanelSizesSeparateOfferListDetailsAndFooterActions() {
        for (int width = 304; width <= 600; width += 8) {
            for (int height = 224; height <= 340; height += 4) {
                var layout = new RewardPanelLayout(width, height);
                assertTrue(68 + (layout.pageSize() - 1) * 25 + 21 <= layout.pagingY(), "Offer buttons must fit before pagination");
                assertTrue(layout.pagingY() + 20 <= layout.utilityY());
                assertTrue(layout.utilityY() + 20 <= layout.actionY());
                assertTrue(layout.actionY() + 20 <= height - 25, "Claim and return must not overlap Done");
                assertTrue(10 + layout.listWidth() < layout.detailX(), "Return/list column must not overlap claim/details column");
                assertTrue(layout.detailX() + layout.detailWidth() <= width - 10);
                assertTrue(layout.detailTop() >= 95 + 20 && layout.detailBottom() <= layout.utilityY());
                assertTrue(layout.detailBottom() > layout.detailTop(), "Small windows retain a scrollable reward detail viewport");
            }
        }
    }
}
