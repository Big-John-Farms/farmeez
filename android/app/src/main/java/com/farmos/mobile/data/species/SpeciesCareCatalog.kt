package com.farmos.mobile.data.species

import com.farmos.mobile.data.local.entity.AssetType

// build61 — bundled, offline species care library. Every entry is concise, bilingual
// (EN/TH), and written for the climate of Thailand: hot-dry Mar–May
// (38–40°C), rainy Jun–Oct (heavy afternoon downpours), cool-dry Nov–Feb (18–33°C).
// Matching is name-based (EN/TH/aliases); the matched entry supplies:
//   - a care snapshot persisted on the asset (careScheduleEn/Th),
//   - expected harvest date (growingDays) at add time,
//   - gestation/grow-out defaults (BREEDING/BIRTH side effects).
data class SpeciesCare(
    val key: String,
    val type: AssetType,
    val speciesEn: String,
    val speciesTh: String,
    val aliases: List<String> = emptyList(),
    val growingDays: Int = 0,
    val gestationDays: Int = 0,
    val careEn: String,
    val careTh: String
)

object SpeciesCareCatalog {

    val all: List<SpeciesCare> = listOf(
        // ---- vegetables / herbs (rainy-season friendly, hot-tolerant) ----
        SpeciesCare("tomato", AssetType.PLANT, "Tomato", "มะเขือเทศ", listOf("tomatoes"),
            60, 0,
            "Plant Nov-Dec (cool season). Water daily, drip before 8am. Fertilize every 2 weeks (15-15-15 + chicken manure monthly). Stake and prune side shoots. Watch fruit borer Jun-Oct.",
            "ปลูกช่วง พ.ย.-ธ.ค. รดน้ำทุกวัน ตอนเช้าก่อน 8 โมง ใส่ปุ๋ยสูตร 15-15-15 ทุก 2 สัปดาห์ แต่งกิ่งข้างสม่ำเสมอ ระวังหนอนเจาะผลช่วงหน้าฝน"),
        SpeciesCare("chili", AssetType.PLANT, "Bird's eye chili", "พริกขี้หนู", listOf("chili", "chilli", "pepper"),
            75, 0,
            "Plant early rainy season (Jun). Water every 1-2 days; avoid soggy soil. Fertilize 15-15-15 every 3 weeks, boost with 13-13-21 at flowering. Prune spent branches. Watch thrips in dry heat.",
            "ปลูกต้นฤดูฝน (มิ.ย.) รดน้ำวันเว้นวัน อย่าให้แฉะ ใส่ปุ๋ย 15-15-15 ทุก 3 สัปดาห์ เปลี่ยนเป็น 13-13-21 ช่วงออกดอก เก็บพริกเรื่อย ๆ ระวังเพลี้ยไฟหน้าร้อน"),
        SpeciesCare("eggplant", AssetType.PLANT, "Eggplant", "มะเขือยาว", emptyList(),
            70, 0,
            "Sow Apr-May for the rainy season. Water daily in dry weeks. Fertilize monthly (15-15-15). Prune lower leaves for airflow; harvest young fruit every 2-3 days.",
            "เพาะเมล็ด เม.ย.-พ.ค. เพื่อรับหน้าฝน รดน้ำทุกวันช่วงแล้ง ใส่ปุ๋ยเดือนละครั้ง ตัดใบล่างเพื่อระบายอากาศ เก็บผลอ่อนทุก 2-3 วัน"),
        SpeciesCare("cucumber", AssetType.PLANT, "Cucumber", "แตงกวา", emptyList(),
            45, 0,
            "Fast crop: sow Nov or early Jun. Water daily, trellis vines. Fertilize 15-15-15 weekly (light). Pick every morning before fruit seeds harden. Powdery mildew in cool damp — spray sulfur.",
            "ปลูกเร็ว: พ.ย. หรือต้นมิ.ย. รดน้ำทุกวัน ทำค้างให้เลื้อย ใส่ปุ๋ยบาง ๆ ทุกสัปดาห์ เก็บผลตอนเช้าทุกวัน โรคราแป้งช่วงเย็นชื้น ฉีดกำมะถัน"),
        SpeciesCare("sweet_basil", AssetType.PLANT, "Holy basil", "กะเพรา", listOf("basil", "sweet basil"),
            30, 0,
            "Sow any month in Thailand. Water daily, pinch flower buds to keep leaves tender. Fertilize lightly monthly. Harvest tops from week 4.",
            "ปลูกได้ทุกเดือน รดน้ำทุกวัน เด็ดยอดดอกทิ้งเพื่อให้ใบอ่อน ใส่ปุ๋ยเบา ๆ เดือนละครั้ง เก็บยอดได้ตั้งแต่สัปดาห์ที่ 4"),
        SpeciesCare("thai_basil", AssetType.PLANT, "Thai basil", "โหระพา", listOf("basil"),
            35, 0,
            "Same care as holy basil; plant after rains start. Water daily, fertilize monthly, pick tops weekly to keep it bushy.",
            "ดูแลเหมือนกะเพรา ปลูกหลังเข้าฤดูฝน รดน้ำทุกวัน ใส่ปุ๋ยเดือนละครั้ง เด็ดยอดทุกสัปดาห์เพื่อให้แตกกิ่ง"),
        SpeciesCare("okra", AssetType.PLANT, "Okra", "กระเจี๊ยบเขียว", listOf("lady finger"),
            55, 0,
            "Plant Jun-Jul (rainy). Drought-tolerant; water 3x/week. Fertilize monthly 15-15-15. Harvest pods daily at 8-10cm before they toughen.",
            "ปลูก มิ.ย.-ก.ค. ทนแล้ง รดน้ำสัปดาห์ละ 3 ครั้ง ใส่ปุ๋ยเดือนละครั้ง เก็บฝักยาว 8-10 ซม. ทุกวัน อย่าให้แก่"),
        SpeciesCare("water_spinach", AssetType.PLANT, "Water spinach", "ผักบุ้งจีน", listOf("morning glory"),
            25, 0,
            "Sow Mar-Nov, thrives in heat. Keep soil moist, water twice daily in hot weeks. Fertilize lightly weekly. Cut and re-grows 3-4 times.",
            "หว่าน มี.ค.-พ.ย. ทนร้อนมาก รดน้ำวันละ 2 ครั้งช่วงแล้ง ใส่ปุ๋ยเบา ๆ ทุกสัปดาห์ ตัดยอดแล้วแตกใหม่ได้ 3-4 รอบ"),
        SpeciesCare("lettuce", AssetType.PLANT, "Lettuce", "ผักกาดหอม", emptyList(),
            45, 0,
            "Cool-season only: plant Nov-Feb. Water daily morning; mulch to keep roots cool. Fertilize 15-15-15 every 2 weeks. Bolt-proof varieties for Thailand heat.",
            "เป็นผักหนาว: ปลูก พ.ย.-ก.พ. รดน้ำทุกวันตอนเช้า คลุมฟางกันร้อน ใส่ปุ๋ยทุก 2 สัปดาห์ เลือกพันธุ์ทนร้อน"),
        SpeciesCare("cabbage", AssetType.PLANT, "Cabbage", "กะหล่ำปลี", emptyList(),
            75, 0,
            "Plant Nov-Jan. Water daily, never dry out during head formation. Fertilize weekly 15-15-15 then 13-13-21. Watch diamondback moth in cool months.",
            "ปลูก พ.ย.-ม.ค. รดน้ำทุกวัน อย่าให้ขาดน้ำช่วงตั้งหัว ใส่ปุ๋ยทุกสัปดาห์ ระวังหนอนใยผักช่วงหนาว"),
        SpeciesCare("pumpkin", AssetType.PLANT, "Pumpkin", "ฟักทอง", emptyList(),
            90, 0,
            "Sow after first rains (Jun). Water every 2-3 days. Fertilize monthly 15-15-15; hand-pollinate morning flowers. Harvest when vine dries and rind hardens.",
            "หว่านหลังฝนแรก (มิ.ย.) รดน้ำทุก 2-3 วัน ใส่ปุ๋ยเดือนละครั้ง ผสมเกสรด้วยมือตอนเช้า เก็บเมื่อเถาแห้ง เปลือกแข็ง"),
        SpeciesCare("lemongrass", AssetType.PLANT, "Lemongrass", "ตะไคร้", emptyList(),
            60, 0,
            "Plant any month; drought-hardy. Water 2-3x/week. Cut back every 2 months to keep clumps productive. No special feeding needed.",
            "ปลูกได้ทุกเดือน ทนแล้ง รดน้ำสัปดาห์ละ 2-3 ครั้ง ตัดแต่งกอทุก 2 เดือน ไม่ต้องใส่ปุ๋ยมาก"),
        SpeciesCare("pineapple", AssetType.PLANT, "Pineapple", "สับปะรด", emptyList(),
            90, 0,
            "Suckers at start of rainy season. Water weekly in dry months. Fertilize 2x (21-0-0 + potassium at flower). Wrap fruit or harvest at 25% yellow.",
            "ปลูกหน่อต้นฤดูฝน รดน้ำทุกสัปดาห์ช่วงแล้ง ใส่ปุ๋ย 2 ครั้ง เก็บผลเมื่อเหลือง 25%"),
        SpeciesCare("watermelon", AssetType.PLANT, "Watermelon", "แตงโม", emptyList(),
            70, 0,
            "Sow Dec-Feb on raised beds. Water daily until fruit set, then every 2 days. Fertilize 15-15-15 weekly. Harvest when tendril near fruit dries.",
            "ปลูก ธ.ค.-ก.พ. บนแปลงยกร่อง รดน้ำทุกวันจนติดผลแล้ววันเว้นวัน ใส่ปุ๋ยทุกสัปดาห์ เก็บเมื่อมือแตงโมแห้ง"),
        SpeciesCare("long_bean", AssetType.PLANT, "Long bean", "ถั่วฝักยาว", emptyList(),
            55, 0,
            "Sow Jun-Aug. Water daily. Fertilize 15-15-15 every 2 weeks. Pick pods every 2 days before seeds bulge.",
            "ปลูก มิ.ย.-ส.ค. รดน้ำทุกวัน ใส่ปุ๋ยทุก 2 สัปดาห์ เก็บฝักทุก 2 วันก่อนเมล็ดโป่ง"),
        SpeciesCare("taro", AssetType.PLANT, "Taro", "เผือก", listOf("colocasia"),
            120, 0,
            "Plant Apr-May on flooded/raised bed. Keep soil moist, water daily in dry weeks. Fertilize monthly. Harvest when leaves yellow.",
            "ปลูก เม.ย.-พ.ค. รดน้ำทุกวันช่วงแล้ง ใส่ปุ๋ยเดือนละครั้ง เก็บเมื่อใบเหลือง"),
        SpeciesCare("ginger", AssetType.PLANT, "Ginger", "ขิง", emptyList(),
            120, 0,
            "Plant Mar-Apr; needs shade 50% in hot months. Water daily. Fertilize monthly (13-13-21). Harvest young ginger from month 4.",
            "ปลูก มี.ค.-เม.ย. ควรพรางแสง 50% หน้าร้อน รดน้ำทุกวัน ใส่ปุ๋ยเดือนละครั้ง เก็บขิงอ่อนได้ตั้งแต่เดือนที่ 4"),
        SpeciesCare("garlic", AssetType.PLANT, "Garlic", "กระเทียม", emptyList(),
            100, 0,
            "Plant cloves Oct-Nov in the cool months. Water every 3-4 days, stop 2 weeks before harvest. Fertilize 15-15-15 monthly.",
            "ปลูกหัวช่วง ต.ค.-พ.ย. รดน้ำทุก 3-4 วัน งดน้ำก่อนเก็บ 2 สัปดาห์ ใส่ปุ๋ยเดือนละครั้ง"),
        SpeciesCare("shallot", AssetType.PLANT, "Shallot", "หอมแดง", emptyList(),
            75, 0,
            "Plant Nov-Dec. Water every 3 days. Fertilize once at week 3 (15-15-15). Dry bulbs 1 week after pulling.",
            "ปลูก พ.ย.-ธ.ค. รดน้ำทุก 3 วัน ใส่ปุ๋ยครั้งเดียวสัปดาห์ที่ 3 ตากหัว 1 สัปดาห์หลังเก็บ"),
        SpeciesCare("dragon_fruit", AssetType.PLANT, "Dragon fruit", "แก้วมังกร", listOf("pitaya"),
            120, 0,
            "Needs concrete post + trellis; flowers Nov-Jun in Thailand. Water weekly dry season, less in rain. Fertilize 13-13-21 monthly at flowering.",
            "ต้องมีเสาปูนกับแคร่ ดอกช่วง พ.ย.-มิ.ย. รดน้ำทุกสัปดาห์หน้าแล้ง ลดในหน้าฝน ใส่ปุ๋ยเดือนละครั้งช่วงออกดอก"),
        SpeciesCare("jackfruit", AssetType.PLANT, "Jackfruit", "ขนุน", emptyList(),
            120, 0,
            "Fruits twice a year (rainy + cool). Water weekly in dry months when young. Fertilize 2-3x/year (15-15-15 + manure).",
            "ออกผลปีละ 2 ครั้ง รดน้ำทุกสัปดาห์ช่วงแล้งเมื่อต้นอ่อน ใส่ปุ๋ยปีละ 2-3 ครั้ง"),

        // ---- staple / orchard ----
        SpeciesCare("rice", AssetType.PLANT, "Rice (wet)", "ข้าวนา", listOf("paddy"),
            110, 0,
            "Transplant Jun-Jul with the rains; second crop Nov. Keep 5-10cm water, drain 2 weeks before harvest. Fertilize 46-0-0 at tillering, 0-0-60 before booting.",
            "ปักดำ มิ.ย.-ก.ค. ตามฝน นาปรัง พ.ย. รักษาระดับน้ำ 5-10 ซม. ปล่อยแห้งก่อนเก็บ 2 สัปดาห์ ใส่ปุ๋ยยูเรียช่วงแตกกอ โพแทสเซียมช่วงตั้งท้อง"),
        SpeciesCare("corn", AssetType.PLANT, "Corn", "ข้าวโพด", listOf("maize", "sweet corn"),
            85, 0,
            "Sow early rainy season (Jun). Water every 2-3 days. Fertilize 15-15-15 at knee height + again at tasseling. Harvest when silk dries brown.",
            "ปลูกต้นฤดูฝน (มิ.ย.) รดน้ำทุก 2-3 วัน ใส่ปุ๋ยตอนข้าวโพดสูงเท่าข้อเข่าและตอนออกช่อ เก็บเมื่อไหมแห้ง"),
        SpeciesCare("mango", AssetType.PLANT, "Mango", "มะม่วง", emptyList(),
            120, 0,
            "Mature tree needs little: stop water Oct-Dec to force flowering. Fertilize 13-13-21 after harvest. Bag fruit or spray for fruit fly Jan-Apr.",
            "ต้นแก่ดูแลน้อย งดน้ำ ต.ค.-ธ.ค. เพื่อเร่งดอก ใส่ปุ๋ยหลังเก็บผล ห่อผลหรือฉีดยากันแมลงวันทอง ช่วง ม.ค.-เม.ย."),
        SpeciesCare("banana", AssetType.PLANT, "Banana", "กล้วย", listOf("bananas"),
            90, 0,
            "Plant suckers early rainy season. Water weekly dry months; keep 4-6 stems per clump. Fertilize monthly (15-15-15). Cut fruit bunch when fingers round.",
            "ปลูกหน่อต้นฤดูฝน รดน้ำทุกสัปดาห์ช่วงแล้ง ตัดหน่อเหลือ 4-6 ลำ/กอ ใส่ปุ๋ยเดือนละครั้ง ตัดเครือเมื่อผลกลม"),
        SpeciesCare("papaya", AssetType.PLANT, "Papaya", "มะละกอ", emptyList(),
            90, 0,
            "Sow Jan-Feb; fruits 9-10 months. Water 3x/week. Fertilize monthly 15-15-15. Harvest when a yellow streak appears.",
            "เพาะ ม.ค.-ก.พ. เริ่มติดผล 9-10 เดือน รดน้ำสัปดาห์ละ 3 ครั้ง ใส่ปุ๋ยเดือนละครั้ง เก็บเมื่อมีขีดเหลือง"),
        SpeciesCare("guava", AssetType.PLANT, "Guava", "ฝรั่ง", emptyList(),
            75, 0,
            "Fruits year-round in Thailand. Water 3x/week. Fertilize monthly. Bag fruit for quality; prune after each flush.",
            "ออกผลตลอดปี รดน้ำสัปดาห์ละ 3 ครั้ง ใส่ปุ๋ยเดือนละครั้ง ห่อผลเพื่อคุณภาพ ตัดแต่งหลังเก็บแต่ละรุ่น"),
        SpeciesCare("longan", AssetType.PLANT, "Longan", "ลำไย", emptyList(),
            100, 0,
            "Apply 0-0-60 Nov-Dec after cool nights to force flower. Water weekly dry season. Harvest Jun-Jul (rainy) in Thailand.",
            "ใส่ปุ๋ย 0-0-60 พ.ย.-ธ.ค. หลังอากาศเย็นเพื่อเร่งดอก รดน้ำทุกสัปดาห์หน้าแล้ง เก็บผล มิ.ย.-ก.ค."),
        SpeciesCare("cassava", AssetType.PLANT, "Cassava", "มันสำปะหลัง", listOf("tapioca"),
            270, 0,
            "Plant cuttings at first rains (Jun). No irrigation needed. Fertilize 15-15-15 at month 2 and 5. Harvest 9-10 months when leaves yellow.",
            "ปักชำต้นฤดูฝน (มิ.ย.) ไม่ต้องรดน้ำ ใส่ปุ๋ยเดือนที่ 2 และ 5 เก็บเมื่อใบเหลืองอายุ 9-10 เดือน"),
        SpeciesCare("sugarcane", AssetType.PLANT, "Sugarcane", "อ้อย", emptyList(),
            300, 0,
            "Plant at start of rains. Water during severe dry spells. Fertilize 46-0-0 at month 2, 13-13-21 at month 4. Harvest at 10-11 months.",
            "ปลูกต้นฤดูฝน รดน้ำเฉพาะหน้าแล้งจัด ใส่ปุ๋ยเดือนที่ 2 และ 4 เก็บเมื่ออายุ 10-11 เดือน"),

        // ---- livestock ----
        SpeciesCare("pig", AssetType.ANIMAL, "Pig (fattening)", "หมูขุน", listOf("pig", "swine"),
            120, 114,
            "Feed 2x daily (grower feed), clean pen daily, cool water always — shade essential in hot months. Deworm every 6 weeks; vaccinate at 3, 6, 10 weeks. Gestation 114 days.",
            "ให้อาหารวันละ 2 ครั้ง ทำความสะอาดคอกทุกวัน ให้น้ำเย็นตลอดเวลา จำเป็นต้องมีร่มเงา ถ่ายพยาธิทุก 6 สัปดาห์ ฉีดวัคซีน 3, 6, 10 สัปดาห์ ท้องนาน 114 วัน"),
        SpeciesCare("broiler", AssetType.ANIMAL, "Chicken (broiler)", "ไก่เนื้อ", listOf("broiler", "chicken"),
            42, 0,
            "Starter feed 3 weeks, grower after. Clean bedding weekly; ventilate the coop. Water always. Harvest at 6-7 weeks (~1.8-2.2 kg).",
            "อาหารเปิด 3 สัปดาห์ แล้วเปลี่ยนอาหารไก่รุ่น เปลี่ยนวัสดุรองพื้นทุกสัปดาห์ โรงเรือนต้องระบายอากาศ เก็บได้ 6-7 สัปดาห์"),
        SpeciesCare("layer", AssetType.ANIMAL, "Chicken (layer)", "ไก่ไข่", listOf("layer", "hen", "chicken"),
            140, 0,
            "Layers pellet feed from week 18; oyster shell for shell strength. Eggs begin week 20-22. Clean nests daily; shade + cool water in hot months.",
            "ให้อาหารไก่ไข่ตั้งแต่สัปดาห์ที่ 18 เติมเปลือกหอยป่น ไข่เริ่มออกสัปดาห์ที่ 20-22 ทำความสะอาดรังทุกวัน ดูแลเรื่องร่มเงาและน้ำเย็น"),
        SpeciesCare("duck", AssetType.ANIMAL, "Duck (meat)", "เป็ดเนื้อ", listOf("duck"),
            49, 0,
            "Duckling starter 2 weeks then grower. Waterer must be deep enough to dunk bills. Clean pen daily. Harvest at 7 weeks.",
            "อาหารลูกเป็ด 2 สัปดาห์แล้วเปลี่ยนอาหารเป็ดรุ่น ต้องมีน้ำให้ปากจุ่มล้างได้ ทำความสะอาดคอกทุกวัน เก็บได้สัปดาห์ที่ 7"),
        SpeciesCare("muscovy", AssetType.ANIMAL, "Muscovy duck", "เป็ดเทศ", listOf("muscovy"),
            60, 0,
            "Hardier than Pekin; same feed plan. Incubation 35 days. Shade in hot afternoons. Harvest at 8-9 weeks.",
            "เลี้ยงง่ายกว่าเป็ดปักกิ่ง ฟักไข่ 35 วัน ต้องการร่มเงาตอนบ่าย เก็บได้สัปดาห์ที่ 8-9"),
        SpeciesCare("goat", AssetType.ANIMAL, "Goat", "แพะ", listOf("goats"),
            180, 150,
            "Free-range + forage; supplement with bean vine/corn stover. Clean shelter, water daily. Deworm every 8 weeks in rainy season. Gestation 150 days.",
            "ปล่อยแทะเล็มหญ้า เสริมเถาถั่ว/ต้นข้าวโพด คอกสะอาด มีน้ำตลอด ถ่ายพยาธิทุก 8 สัปดาห์หน้าฝน ท้องนาน 150 วัน"),
        SpeciesCare("beef_cattle", AssetType.ANIMAL, "Beef cattle", "วัวเนื้อ", listOf("cow", "cattle", "beef"),
            365, 283,
            "Grazing + rice straw; mineral block always. Clean water trough daily. Vaccinate annually. Gestation 283 days; wean calf at 6 months.",
            "ปล่อยแทะเล็มหญ้า เสริมฟางข้าว มีก้อนแร่ธาตุตลอด ดูแลน้ำสะอาด ฉีดวัคซีนปีละครั้ง ท้องนาน 283 วัน หย่านมลูกที่ 6 เดือน"),
        SpeciesCare("buffalo", AssetType.ANIMAL, "Water buffalo", "ควาย", listOf("buffalo"),
            540, 310,
            "Wallows needed in hot months. Grazing + rice straw; protein supplement in dry season. Gestation 310 days.",
            "ต้องมีปลักให้ลงแช่หน้าร้อน แทะเล็มหญ้าเสริมฟางข้าว เพิ่มโปรตีนหน้าแล้ง ท้องนาน 310 วัน"),
        SpeciesCare("tilapia", AssetType.ANIMAL, "Tilapia", "ปลานิล", listOf("fish"),
            150, 0,
            "Stock 3-5 fish/m². Feed floating pellets 2x daily (4-5% body weight). Maintain 1.5-2m water, top up during hot months. Harvest at 5-6 months.",
            "ปล่อย 3-5 ตัว/ตร.ม. ให้อาหารเม็ดลอยวันละ 2 มื้อ (4-5% ของน้ำหนัก) รักษาระดับน้ำ 1.5-2 ม. เก็บได้ 5-6 เดือน"),
        SpeciesCare("catfish", AssetType.ANIMAL, "Catfish", "ปลาดุก", listOf("fish"),
            90, 0,
            "Stock 30-50/m² in concrete ponds. Feed 30% protein pellets 2-3x daily. Water change weekly (keep bio-filter). Harvest at 3-4 months.",
            "ปล่อย 30-50 ตัว/ตร.ม. ในบ่อซีเมนต์ ให้อาหารโปรตีน 30% วันละ 2-3 มื้อ เปลี่ยนน้ำทุกสัปดาห์ เก็บได้ 3-4 เดือน"),
        SpeciesCare("frog", AssetType.ANIMAL, "Frog (meat)", "กบ", listOf("frog"),
            120, 0,
            "Tadpoles to earthen pond or net house. Feed pellets + insects. Shade cloth over 50% of pond. Harvest at 4 months.",
            "เลี้ยงลูกอ๊อดในบ่อดินหรือโรงเรือนตาข่าย ให้อาหารเม็ด+แมลง พรางแสง 50% เก็บได้ 4 เดือน"),
        SpeciesCare("rabbit", AssetType.ANIMAL, "Rabbit", "กระต่าย", listOf("rabbits"),
            90, 31,
            "Clean wire cage, bedding changed weekly. Fresh grass + pellets; clean water daily. Gestation 31 days; kits wean at 6 weeks.",
            "กรงลวดสะอาด เปลี่ยนพื้นทุกสัปดาห์ ให้หญ้าสด+อาหารเม็ด น้ำสะอาดทุกวัน ท้องนาน 31 วัน แยกลูกที่ 6 สัปดาห์"),
        SpeciesCare("quail", AssetType.ANIMAL, "Quail", "นกกระทา", listOf("quail"),
            35, 0,
            "Layers pellet; eggs from week 6-7. 10-12 birds per laying cage. Ventilated, shady house. Collect eggs twice daily.",
            "ให้อาหารนกกระทาไข่ ออกไข่สัปดาห์ที่ 6-7 เลี้ยง 10-12 ตัว/กรง โรงเรือนระบายอากาศ เก็บไข่วันละ 2 รอบ")
    )

    private val normalized: List<Pair<SpeciesCare, List<String>>> = all.map { entry ->
        val keys = buildList {
            add(entry.speciesEn)
            add(entry.speciesTh)
            addAll(entry.aliases)
        }.map { it.lowercase().trim() }.distinct()
        entry to keys
    }

    fun match(query: String): SpeciesCare? {
        val q = query.lowercase().trim()
        if (q.isEmpty()) return null
        return normalized.firstOrNull { (_, keys) -> keys.any { it == q } }?.first
            ?: normalized.firstOrNull { (_, keys) -> keys.any { it.contains(q) } }?.first
    }

    /** Entries for one asset family (plants/animals) — fills the species picker before typing. */
    fun forType(type: AssetType, limit: Int = 24): List<SpeciesCare> =
        all.filter { it.type == type }.take(limit)

    /** Picker suggestions: common entries when the field is empty, matching ones while typing. */
    fun pickerSuggestions(query: String, type: AssetType, limit: Int = 12): List<SpeciesCare> {
        val q = query.trim()
        if (q.isEmpty()) return forType(type, limit)
        val typed = suggestions(q, limit).filter { it.type == type }
        return typed.ifEmpty { suggestions(q, limit) }
    }

    fun suggestions(query: String, limit: Int = 6): List<SpeciesCare> {
        val q = query.lowercase().trim()
        if (q.isEmpty()) return emptyList()
        return normalized
            .filter { (_, keys) -> keys.any { it.startsWith(q) } }
            .take(limit)
            .ifEmpty {
                normalized.filter { (_, keys) -> keys.any { it.contains(q) } }.take(limit)
            }
            .map { it.first }
    }
}
