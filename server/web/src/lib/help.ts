// W43 Help pages: one short offline page for each of the ten farm jobs in
// SRP section 10. No React, no fetch and no Hub calls live here, so the pages
// open without a network. Pictures are bundled under web/public/help/.
// New Thai lines are drafts and marked TH-REVIEW until a native reader checks them.

export type HelpLang = "en" | "th";

export type HelpText = { en: string; th: string };

export type HelpJob = {
  id: string;
  number: number;
  screen: string;
  screenLabel: HelpText;
  title: HelpText;
  goal: HelpText;
  steps: { en: string[]; th: string[] };
  note?: { en: string; th: string };
  image: { en: string; th: string; alt: HelpText };
};

export const HELP_JOBS: HelpJob[] = [
  {
    id: "morning-check",
    number: 1,
    screen: "/",
    screenLabel: { en: "Overview", th: "ภาพรวม" }, // TH-REVIEW
    title: { en: "Morning check", th: "ตรวจงานตอนเช้า" }, // TH-REVIEW
    goal: {
      en: "See late work, trouble, money, people and the next harvest on one screen.",
      th: "ดูงานที่เลยกำหนด ปัญหา การเงิน คน และการเก็บเกี่ยวครั้งถัดไปในหน้าเดียว", // TH-REVIEW
    },
    steps: {
      en: [
        "Open Overview. It is the first screen after sign-in.",
        "Read Needs you now first. It lists late work, open alerts, overdue treatment holds, low or expired stock, quiet phones and backup trouble.",
        "Check the tiles: today's work, Needs you now, money this month, people today and next harvest.",
        "Tap a line or a tile to open the records behind it.",
      ],
      th: [
        "เปิดภาพรวม เป็นหน้าแรกหลังเข้าสู่ระบบ", // TH-REVIEW
        "อ่าน ต้องดูแลตอนนี้ ก่อน ที่นั่นแสดงงานเลยกำหนด สัญญาณเตือนที่ยังไม่ปิด ระยะเว้นยาที่เลยกำหนด วัสดุใกล้หมดหรือหมดอายุ โทรศัพท์ที่เงียบหาย และปัญหาการสำรองข้อมูล", // TH-REVIEW
        "ตรวจการ์ดตัวเลข: งานวันนี้ ต้องดูแลตอนนี้ การเงินเดือนนี้ คนวันนี้ และเก็บเกี่ยวครั้งถัดไป", // TH-REVIEW
        "แตะบรรทัดหรือการ์ดเพื่อเปิดบันทึกที่เกี่ยวข้อง", // TH-REVIEW
      ],
    },
    image: {
      en: "/help/01-morning-check.en.png",
      th: "/help/01-morning-check.th.png",
      alt: { en: "Overview screen with the Needs you now list", th: "หน้าภาพรวมกับรายการต้องดูแลตอนนี้" }, // TH-REVIEW
    },
  },
  {
    id: "feed-pond",
    number: 2,
    screen: "/tasks",
    screenLabel: { en: "Work", th: "งาน" }, // TH-REVIEW
    title: { en: "Feed a pond", th: "ให้อาหารบ่อ" }, // TH-REVIEW
    goal: {
      en: "Record feeding from a task. The feed stock goes down once.",
      th: "บันทึกการให้อาหารจากงาน วัสดุอาหารจะลดลงหนึ่งครั้ง", // TH-REVIEW
    },
    steps: {
      en: [
        "Open Work, press New task, choose the type Feeding and save.",
        "Open the task and add the pond and the feed item under Items, then save.",
        "Open the task, press Mark done, type the quantity and unit (for example 2 kg), then press Mark done in the dialog.",
        "Check the feed item in Stock: the feeding makes one stock move and lowers the quantity by the amount fed.",
      ],
      th: [
        "เปิดงาน กด งานใหม่ เลือกประเภท ให้อาหาร แล้วบันทึก", // TH-REVIEW
        "เปิดงาน เพิ่มบ่อและรายการอาหารในช่องรายการ แล้วบันทึก", // TH-REVIEW
        "เปิดงาน กด ทำเสร็จแล้ว ใส่ปริมาณและหน่วย (เช่น 2 กก.) แล้วกด ทำเสร็จแล้ว ในหน้าต่างยืนยัน", // TH-REVIEW
        "ตรวจรายการอาหารในคลังวัสดุ: การให้อาหารทำให้มีการเคลื่อนไหววัสดุหนึ่งรายการและยอดคงเหลือลดลงตามปริมาณที่ให้", // TH-REVIEW
      ],
    },
    note: {
      en: "Tested result: feeding 2 kg made one stock move and changed 20 kg to 18 kg.",
      th: "ผลที่ทดสอบ: ให้อาหาร 2 กก. ทำให้มีการเคลื่อนไหววัสดุหนึ่งรายการ และยอดเปลี่ยนจาก 20 กก. เป็น 18 กก.", // TH-REVIEW
    },
    image: {
      en: "/help/02-feed-pond.en.png",
      th: "/help/02-feed-pond.th.png",
      alt: { en: "Feed completion dialog with quantity and unit", th: "หน้าต่างยืนยันการให้อาหารพร้อมปริมาณและหน่วย" }, // TH-REVIEW
    },
  },
  {
    id: "treat-goat",
    number: 3,
    screen: "/holds",
    screenLabel: { en: "Treatment holds", th: "เว้นระยะยา" }, // TH-REVIEW
    title: { en: "Treat a goat", th: "รักษาแพะ" }, // TH-REVIEW
    goal: {
      en: "Put a treatment hold on an animal with a typed release date. A sale before that date is blocked.",
      th: "ใส่ระยะเว้นยาให้สัตว์พร้อมวันที่ปลดที่ต้องพิมพ์เอง การขายก่อนวันนั้นจะถูกบล็อก", // TH-REVIEW
    },
    steps: {
      en: [
        "Open Treatment holds and press Add treatment hold.",
        "Choose the animal and type the product or medicine, reason, affected output, release date and where the date came from. The release date starts empty.",
        "Save the hold. The item page shows the treatment hold warning.",
        "While the hold is active, the sale form does not offer harvest from that animal. A harvest already added from it is marked not sellable.",
      ],
      th: [
        "เปิด เว้นระยะยา แล้วกด เพิ่มระยะเว้นยา", // TH-REVIEW
        "เลือกสัตว์ แล้วพิมพ์ชื่อยา เหตุผล ผลผลิตที่ได้รับผล วันที่ปลดได้ และแหล่งที่มาของวันที่ วันที่ปลดได้จะว่างไว้ก่อน", // TH-REVIEW
        "บันทึกระยะเว้นยา หน้ารายการจะแสดงคำเตือนระยะเว้นยา", // TH-REVIEW
        "ระหว่างที่ยังเว้นระยะยา แบบขายจะไม่แสดงผลผลิตจากสัตว์ตัวนั้น ผลผลิตที่เพิ่มไว้แล้วจะถูกทำเครื่องหมายว่าขายไม่ได้", // TH-REVIEW
      ],
    },
    note: {
      en: "Tested result: a sale tried before the release date was refused with the hold sentence.",
      th: "ผลที่ทดสอบ: การขายที่ลองก่อนวันปลดถูกปฏิเสธพร้อมข้อความเรื่องระยะเว้นยา", // TH-REVIEW
    },
    image: {
      en: "/help/03-treat-goat.en.png",
      th: "/help/03-treat-goat.th.png",
      alt: { en: "Treatment holds page with the new hold", th: "หน้าเว้นระยะยาพร้อมรายการที่เพิ่มใหม่" }, // TH-REVIEW
    },
  },
  {
    id: "weigh-batch",
    number: 4,
    screen: "/items",
    screenLabel: { en: "All items", th: "ทุกรายการ" }, // TH-REVIEW
    title: { en: "Weigh a batch", th: "ชั่งน้ำหนักรุ่น" }, // TH-REVIEW
    goal: {
      en: "Record a sample weight and follow the average over time.",
      th: "บันทึกน้ำหนักตัวอย่างและดูค่าเฉลี่ยตามเวลา", // TH-REVIEW
    },
    steps: {
      en: [
        "Open the item page and open the Weighing tab.",
        "Press Add weighing. Enter the date, number of animals and total weight, then Save.",
        "The average is total weight divided by the number of animals. In the test, 5 animals at 25 kg gave 5 kg and 4 animals at 24 kg gave 6 kg.",
        "The latest average and the trend table show each weighing.",
      ],
      th: [
        "เปิดหน้ารายการ แล้วเปิดแท็บ ชั่งน้ำหนัก", // TH-REVIEW
        "กด เพิ่มการชั่งน้ำหนัก ใส่วันที่ จำนวนที่ชั่ง และน้ำหนักรวม แล้วกด บันทึก", // TH-REVIEW
        "ค่าเฉลี่ยคือน้ำหนักรวมหารด้วยจำนวนที่ชั่ง ในการทดสอบ 5 ตัว 25 กก. ได้ 5 กก. และ 4 ตัว 24 กก. ได้ 6 กก.", // TH-REVIEW
        "ค่าเฉลี่ยล่าสุดและตารางแนวโน้มแสดงการชั่งแต่ละครั้ง", // TH-REVIEW
      ],
    },
    image: {
      en: "/help/04-weigh-batch.en.png",
      th: "/help/04-weigh-batch.th.png",
      alt: { en: "Weighing tab with the trend table", th: "แท็บชั่งน้ำหนักพร้อมตารางแนวโน้ม" }, // TH-REVIEW
    },
  },
  {
    id: "start-plan",
    number: 5,
    screen: "/crop-plan",
    screenLabel: { en: "Crop plan", th: "แผนเพาะปลูก" }, // TH-REVIEW
    title: { en: "Start from a plan", th: "เริ่มจากแผน" }, // TH-REVIEW
    goal: {
      en: "Make a crop plan, check the dates, and create the jobs in one step.",
      th: "สร้างแผนเพาะปลูก ตรวจวันที่ แล้วสร้างงานทั้งหมดในครั้งเดียว", // TH-REVIEW
    },
    steps: {
      en: [
        "Open Crop plan and press Make a crop plan. Owners and managers can use this page.",
        "Type the crop or field name. Add each job with a title and day number; press Add another job for more.",
        "Press Next to see the dates. The preview lists the jobs and dates before anything is created.",
        "Press Make this plan. The Hub creates tasks with the same titles, types, days and due dates as the preview.",
        "Press Stop plan when the plan is finished or no longer needed.",
      ],
      th: [
        "เปิด แผนเพาะปลูก แล้วกด สร้างแผนเพาะปลูก เจ้าของและผู้จัดการใช้หน้านี้ได้", // TH-REVIEW
        "พิมพ์ชื่อพืชหรือแปลง เพิ่มงานแต่ละรายการด้วยชื่องานและเลขวัน กด เพิ่มงานอีก หากต้องการเพิ่ม", // TH-REVIEW
        "กด ถัดไป เพื่อดูวันที่ ตัวอย่างจะแสดงงานและวันที่ก่อนมีการสร้างจริง", // TH-REVIEW
        "กด สร้างแผนนี้ ฮับจะสร้างงานที่มีชื่องาน ประเภท เลขวัน และวันครบกำหนดเหมือนกับตัวอย่าง", // TH-REVIEW
        "กด หยุดแผน เมื่อแผนเสร็จหรือไม่ต้องใช้แล้ว", // TH-REVIEW
      ],
    },
    image: {
      en: "/help/05-start-plan.en.png",
      th: "/help/05-start-plan.th.png",
      alt: { en: "Crop plan preview with dates", th: "ตัวอย่างแผนเพาะปลูกพร้อมวันที่" }, // TH-REVIEW
    },
  },
  {
    id: "harvest-sell",
    number: 6,
    screen: "/sales",
    screenLabel: { en: "Sales & harvest", th: "ขายและเก็บเกี่ยว" }, // TH-REVIEW
    title: { en: "Harvest and sell", th: "เก็บเกี่ยวและขาย" }, // TH-REVIEW
    goal: {
      en: "Add a harvest and sell part of it. Stock left and money in agree with the sale.",
      th: "เพิ่มผลผลิตที่เก็บเกี่ยวและขายบางส่วน ยอดคงเหลือและเงินเข้าตรงกับการขาย", // TH-REVIEW
    },
    steps: {
      en: [
        "Open Sales & harvest and press Add harvest. Choose the item, type the product, unit and quantity, then Save.",
        "Press Add sale. Choose the harvest, type the customer, quantity, unit price and receipt number, then Save.",
        "Check what is left on the harvest row. In the test, 10 kg harvested and 4 kg sold at 100 left 6 kg and 400 total.",
        "Open the receipt PDF to check the sale. Money records what was received once.",
      ],
      th: [
        "เปิด ขายและเก็บเกี่ยว แล้วกด เพิ่มผลผลิตที่เก็บเกี่ยว เลือกรายการ พิมพ์ชื่อสินค้า หน่วย และปริมาณ แล้วกด บันทึก", // TH-REVIEW
        "กด เพิ่มการขาย เลือกผลผลิตที่ขาย พิมพ์ลูกค้า ปริมาณ ราคาต่อหน่วย และเลขที่ใบเสร็จ แล้วกด บันทึก", // TH-REVIEW
        "ตรวจยอดคงเหลือในแถวผลผลิต ในการทดสอบ เก็บเกี่ยว 10 กก. ขาย 4 กก. ราคา 100 เหลือ 6 กก. และยอดรวม 400", // TH-REVIEW
        "เปิดไฟล์ใบเสร็จ PDF เพื่อตรวจการขาย การเงินบันทึกยอดที่รับเงินจริงหนึ่งครั้ง", // TH-REVIEW
      ],
    },
    image: {
      en: "/help/06-harvest-sell.en.png",
      th: "/help/06-harvest-sell.th.png",
      alt: { en: "Sales page after the sale with receipt", th: "หน้าขายและเก็บเกี่ยวหลังการขายพร้อมใบเสร็จ" }, // TH-REVIEW
    },
  },
  {
    id: "buy-feed",
    number: 7,
    screen: "/stock",
    screenLabel: { en: "Stock", th: "คลังวัสดุ" }, // TH-REVIEW
    title: { en: "Buy feed", th: "ซื้ออาหาร" }, // TH-REVIEW
    goal: {
      en: "Buy feed into stock. One stock move and one money entry are saved.",
      th: "ซื้ออาหารเข้าคลังวัสดุ มีการเคลื่อนไหววัสดุหนึ่งรายการและรายการเงินหนึ่งรายการ", // TH-REVIEW
    },
    steps: {
      en: [
        "Open Stock and press Add stock move.",
        "Choose the item, type the quantity and total cost, choose the reason Bought and a money group, then Save.",
        "Check Stock levels: the quantity goes up by the amount bought.",
        "Open Money to see the money out entry. In the test, 100 kg for 2,500 made one stock move and one money out of 2,500.",
      ],
      th: [
        "เปิด คลังวัสดุ แล้วกด เพิ่มการเคลื่อนไหววัสดุ", // TH-REVIEW
        "เลือกรายการ พิมพ์ปริมาณและต้นทุนรวม เลือกเหตุผล ซื้อเข้า และหมวดเงิน แล้วกด บันทึก", // TH-REVIEW
        "ตรวจ คงเหลือวัสดุ: ปริมาณเพิ่มขึ้นตามจำนวนที่ซื้อ", // TH-REVIEW
        "เปิด การเงิน เพื่อดูรายการเงินออก ในการทดสอบ ซื้อ 100 กก. ราคา 2,500 ทำให้มีการเคลื่อนไหววัสดุหนึ่งรายการและเงินออก 2,500 หนึ่งรายการ", // TH-REVIEW
      ],
    },
    image: {
      en: "/help/07-buy-feed.en.png",
      th: "/help/07-buy-feed.th.png",
      alt: { en: "Stock levels after buying feed", th: "คงเหลือวัสดุหลังซื้ออาหาร" }, // TH-REVIEW
    },
  },
  {
    id: "pay-day",
    number: 8,
    screen: "/people",
    screenLabel: { en: "People", th: "ผู้ใช้" }, // TH-REVIEW
    title: { en: "Pay day", th: "วันจ่ายเงิน" }, // TH-REVIEW
    goal: {
      en: "Add the people who work on the farm and set how they sign in.",
      th: "เพิ่มคนที่ทำงานในฟาร์มและตั้งวิธีเข้าสู่ระบบ", // TH-REVIEW
    },
    steps: {
      en: [
        "Open People. Owners and managers see the list of people; workers see only their own account.",
        "Press Add person. Enter the name, username and role. A worker signs in with a 6-digit PIN; an owner or manager uses a password.",
        "Save. Use the button on a person's card to change a PIN or password.",
        "If this Hub has no Pay day card, keep pay days and wages in the farm's own records.",
      ],
      th: [
        "เปิด ผู้ใช้ เจ้าของและผู้จัดการเห็นรายชื่อคนทั้งหมด คนงานเห็นเฉพาะบัญชีของตัวเอง", // TH-REVIEW
        "กด เพิ่มผู้ใช้ พิมพ์ชื่อ ชื่อผู้ใช้ และบทบาท คนงานเข้าสู่ระบบด้วย PIN 6 หลัก เจ้าของหรือผู้จัดการใช้รหัสผ่าน", // TH-REVIEW
        "กด บันทึก ใช้ปุ่มบนการ์ดของแต่ละคนเพื่อเปลี่ยน PIN หรือรหัสผ่าน", // TH-REVIEW
        "ถ้าฮับนี้ไม่มีการ์ด วันจ่ายเงิน ให้เก็บวันจ่ายเงินและค่าจ้างไว้ในบันทึกของฟาร์มเอง", // TH-REVIEW
      ],
    },
    note: {
      en: "This page covers what the People screen does on this Hub. The ten-jobs test did not run a pay-day step.",
      th: "หน้านี้อธิบายสิ่งที่หน้าผู้ใช้ทำได้บนฮับนี้ การทดสอบงาน 10 อย่างไม่ได้ทดสอบขั้นตอนวันจ่ายเงิน", // TH-REVIEW
    },
    image: {
      en: "/help/08-pay-day.svg",
      th: "/help/08-pay-day.svg",
      alt: { en: "People and work diagram", th: "แผนภาพหน้าผู้ใช้และงาน" }, // TH-REVIEW
    },
  },
  {
    id: "made-money",
    number: 9,
    screen: "/money",
    screenLabel: { en: "Money", th: "การเงิน" }, // TH-REVIEW
    title: { en: "What made money", th: "อะไรทำเงิน" }, // TH-REVIEW
    goal: {
      en: "Check money totals and groups against the entries behind them.",
      th: "ตรวจยอดรวมและกลุ่มเงินเทียบกับรายการบันทึกด้านหลัง", // TH-REVIEW
    },
    steps: {
      en: [
        "Open Money. The tiles show cash on hand, money in, money out and the forecast.",
        "Check Money by group and the entries list below.",
        "Make sure the totals and groups match the rows. In the test, Money showed out 4,500, in 400, net -4,100 and 3 rows.",
        "Use the period picker and the filters to look at other records.",
      ],
      th: [
        "เปิด การเงิน การ์ดตัวเลขแสดงเงินสดคงเหลือ เงินเข้า เงินออก และคาดการณ์", // TH-REVIEW
        "ตรวจ เงินเข้า-ออกตามกลุ่ม และรายการด้านล่าง", // TH-REVIEW
        "ตรวจให้ยอดรวมและกลุ่มตรงกับแถว ในการทดสอบ การเงินแสดงออก 4,500 เข้า 400 สุทธิ -4,100 และ 3 แถว", // TH-REVIEW
        "ใช้ตัวเลือกช่วงเวลาและตัวกรองเพื่อดูบันทึกอื่น ๆ", // TH-REVIEW
      ],
    },
    image: {
      en: "/help/09-made-money.en.png",
      th: "/help/09-made-money.th.png",
      alt: { en: "Money page with totals and entries", th: "หน้าการเงินพร้อมยอดรวมและรายการ" }, // TH-REVIEW
    },
  },
  {
    id: "hub-died",
    number: 10,
    screen: "/settings",
    screenLabel: { en: "Settings", th: "ตั้งค่า" }, // TH-REVIEW
    title: { en: "Hub died", th: "ฮับเสีย" }, // TH-REVIEW
    goal: {
      en: "Back up the Hub and check that the backup can be restored.",
      th: "สำรองข้อมูลฮับและตรวจว่าข้อมูลสำรองกู้คืนได้", // TH-REVIEW
    },
    steps: {
      en: [
        "Open Settings and press Back up now. Wait until the last backup shows that it is okay.",
        "Press Restore. Type the owner password and choose the backup to go back to.",
        "Press Check this backup. In the test, the backup passed the check and the restore confirmation field appeared.",
        "The check does not restore the farm by itself. Restoring needs the next confirmation step.",
      ],
      th: [
        "เปิด ตั้งค่า แล้วกด สำรองข้อมูลตอนนี้ รอจนกว่าข้อมูลสำรองล่าสุดจะแสดงว่าใช้ได้", // TH-REVIEW
        "กด กู้คืน พิมพ์รหัสผ่านเจ้าของ และเลือกข้อมูลสำรองที่จะย้อนกลับไป", // TH-REVIEW
        "กด ตรวจข้อมูลสำรองนี้ ในการทดสอบ ข้อมูลสำรองผ่านการตรวจและช่องยืนยันการกู้คืนปรากฏขึ้น", // TH-REVIEW
        "การตรวจไม่ได้กู้คืนฟาร์มด้วยตัวเอง การกู้คืนต้องทำขั้นยืนยันถัดไป", // TH-REVIEW
      ],
    },
    note: {
      en: "The ten-jobs test only ran the backup and the restore check. A full restore drill is separate.",
      th: "การทดสอบงาน 10 อย่างทดสอบเฉพาะการสำรองข้อมูลและการตรวจข้อมูลสำรอง การซ้อมกู้คืนเต็มรูปแบบแยกต่างหาก", // TH-REVIEW
    },
    image: {
      en: "/help/10-hub-died.en.png",
      th: "/help/10-hub-died.th.png",
      alt: { en: "Restore check panel after the backup passed", th: "หน้าตรวจข้อมูลสำรองหลังผ่านการตรวจ" }, // TH-REVIEW
    },
  },
];

export function helpJob(id: string | undefined): HelpJob | undefined {
  return HELP_JOBS.find((job) => job.id === id);
}

export function helpText(value: HelpText, lang: HelpLang): string {
  return value[lang];
}
