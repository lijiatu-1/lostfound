package com.example.lostfound.config;

import java.util.List;

/**
 * dev 演示帖与演示图片的共享描述。只用于 dev profile 的数据兜底和演示图片，
 * 不参与生产逻辑；物品仍按发布者 + 类型 + 标题 + 描述 + 地点完整文本识别。
 */
final class DemoSeedCatalog {

    record DemoSeed(String publisherOpenid, String type, String title, String description,
                    String locationName, String mediaFile, long createdMinutesAgo) {
    }

    static final List<DemoSeed> VISIBLE_SEEDS = List.of(
            new DemoSeed("mock_openid_demo", "lost", "苹果AirPods Pro蓝牙耳机",
                    "白色充电盒，左耳耳机丢失，在图书馆自习时发现不见。耳机是上周刚买的，充电盒上有轻微划痕。",
                    "图书馆三楼自习室", "airpods.jpg", 25),
            new DemoSeed("mock_openid_demo", "lost", "华为Mate40手机",
                    "黑色手机，带蓝色手机壳，屏幕右上角有轻微裂痕。",
                    "一食堂二楼", "mate40.jpg", 3 * 60),
            new DemoSeed("mock_openid_user2", "lost", "学生证",
                    "计算机学院学生证，姓名李四。在教学楼A栋丢失。",
                    "教学楼A栋", "student-card.jpg", 24 * 60),
            new DemoSeed("mock_openid_user2", "found", "蓝色钱包",
                    "在体育馆门口捡到蓝色钱包一个，内有现金和银行卡。",
                    "体育馆门口", "wallet.jpg", 45),
            new DemoSeed("mock_openid_demo", "found", "小米充电宝",
                    "白色充电宝，10000mAh，在图书馆一楼捡到。",
                    "图书馆一楼", "power-bank.jpg", 5 * 60),
            new DemoSeed("mock_openid_user2", "found", "雨伞",
                    "深蓝色长柄雨伞，在教学楼B栋一楼大厅捡到。",
                    "教学楼B栋", "umbrella.jpg", 2 * 24 * 60),
            new DemoSeed("mock_openid_user2", "found", "水杯",
                    "粉色保温杯，在教室最后一排捡到。",
                    "教学楼C栋301", "water-bottle.jpg", 6 * 60)
    );

    private DemoSeedCatalog() {
    }
}
