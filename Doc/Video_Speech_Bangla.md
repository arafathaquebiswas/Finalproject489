# SafeStitch Business — ভিডিওর বাংলা স্পিচ (role অনুযায়ী ধাপে ধাপে)

প্রতিটা ধাপে আছে:
- **করবেন:** ফোনে কী চাপবেন।
- **বলবেন:** যা মুখে বলবেন।

ধাপগুলো এমনভাবে সাজানো যে এক role-এর কাজ পরের role-এ গিয়ে দেখা যায়: Customer order দেয় → Seller confirm করে → Operations বানিয়ে পাঠায় → Holder invoice আর টাকা নেয় → Main Boss dashboard-এ সব দেখে।

**Role বদলানোর নিয়ম (প্রতিবার একই):** Home-এর উপরে ডানে **Account icon** → **Sign out** → আবার **Sign out** (নিশ্চিত করতে) → Sign in পেজে **Demo accounts** থেকে পরের জনের পাশে **Sign in**।

**রেকর্ডের আগে:** Mac-এ সার্ভার চালু (`HOST=0.0.0.0 scripts/dev.sh`), Mac জাগিয়ে রাখা (`caffeinate -dims`), ফোন আর Mac একই Wi-Fi-তে।

---

## ধাপ ১ — শুরু (অ্যাপ খোলা, Sign in পেজ)

**করবেন:** অ্যাপ খুলুন। Sign in পেজে Demo accounts লিস্ট একটু স্ক্রল করে দেখান।

**বলবেন:**
"আসসালামু আলাইকুম স্যার। আমি আরাফাত হক বিশ্বাস, স্টুডেন্ট আইডি ২৪২৪১৩২৫। এটা আমার CSE489 ফাইনাল প্রজেক্ট, নাম **SafeStitch Business**।

এই অ্যাপটা একটা গার্মেন্টস কোম্পানির জন্য, যাদের কয়েকটা আলাদা গার্মেন্টস ব্যবসা আছে। অ্যাপে buyer, meeting, order, production, stock, invoice, payment, cash আর profit, chat আর video call, notification, dashboard আর Excel আছে। সাথে factory-র safety-র জন্য দুটো কাজ আছে: মেশিনের inspection, আর hazard বা বিপদের রিপোর্ট।

অ্যাপে পাঁচ ধরনের user আছে: Main Boss, Business Holder, Seller, Operations Staff আর Customer। প্রত্যেকে শুধু নিজের কাজের জিনিস দেখে। আর কে কী করতে পারবে, সেটা সার্ভার প্রতিটা request-এ চেক করে।

এখানে demo account গুলো আছে, tap করলেই সেই role দিয়ে ঢোকা যায়। এটা শুধু development version-এ দেখায়, আসল অ্যাপে দেখাবে না। আমি একটা একটা role দিয়ে ঢুকে পুরো কাজটা দেখাচ্ছি।"

---

## ধাপ ২ — Main Boss (`dev.boss`): পুরো কোম্পানির মালিক

**করবেন:** Main Boss-এর পাশে **Sign in**। Home-এর tile গুলো আস্তে স্ক্রল করুন।

**বলবেন:**
"প্রথমে Main Boss হিসেবে ঢুকলাম। Main Boss পুরো কোম্পানির মালিক, তাই তিনি সব ব্যবসার সব কিছু দেখতে পান। দেখুন, এখানে ১৭টা tile আছে। পরে অন্য role দিয়ে ঢুকলে দেখবেন tile কমে যায়।"

**করবেন:** **Businesses** tile।

**বলবেন:**
"এখানে কোম্পানির সব ব্যবসা আছে, যেমন ALP মানে Alpha Knitwear, আর BRV মানে Bravo Denim। 'Add a business' দিয়ে নতুন ব্যবসা যোগ করা যায়। এটা শুধু Main Boss পারেন।"

**করবেন:** Back → **Staff & roles** → কোনো একজনকে tap।

**বলবেন:**
"এখানে কর্মীদের role দেওয়া হয়। 'Add' দিয়ে নতুন কর্মী যোগ করলে অ্যাপ একটা temporary password দেয়, কর্মী প্রথমবার ঢুকে নিজের password বানায়। একজনকে tap করলে দুটো switch আছে: 'Can verify fixed hazards', মানে এই ব্যক্তি hazard ঠিক হয়েছে কিনা যাচাই করতে পারবে, আর 'Can post Excel rows'। এখান থেকে role সরানো আর password reset করা যায়।"

**করবেন:** **Close** → Back → **Audit log** → উপরের filter chip গুলোতে একটু tap।

**বলবেন:**
"এটা Audit log। কে কখন কী করেছে, যেমন order-এর সিদ্ধান্ত, role বদল, টাকার এন্ট্রি, সব এখানে থাকে, আর কিছুই মুছে ফেলা যায় না। এখন আমি Customer হিসেবে ঢুকে একটা order দেব।"

**করবেন:** Sign out।

---

## ধাপ ৩ — Customer (`dev.buyer.a`): order দেওয়া

**করবেন:** Customer-এর পাশে **Sign in**। Home দেখান।

**বলবেন:**
"এখন আমি Customer, মানে buyer কোম্পানি। দেখুন, এখানে মাত্র ৬টা tile। Customer কোনো staff-এর জিনিস বা safety দেখতে পায় না, শুধু নিজের order, meeting, invoice আর মেসেজ।"

**করবেন:** **Catalogue** → একটা style tap → **Order this style**।

**বলবেন:**
"Customer catalogue থেকে জামা বাছাই করে। আমি এই style-টা নিয়ে order দিচ্ছি।"

**করবেন:** pieces, price per piece, **Delivery date**, **Note to the seller** পূরণ → **Place order**।

**বলবেন:**
"এখানে কত piece, প্রতি piece-এর দাম, কবে delivery চাই, আর seller-এর জন্য নোট দিলাম। 'Place order' চাপলাম, order তৈরি হলো, আর seller সাথে সাথে notification পেল। এখন order-এর অবস্থা 'Waiting for seller'।"

**করবেন:** Back → **Meetings** → **Request** → seller বাছাই, Title, Date, Start time → সেভ।

**বলবেন:**
"Customer seller-এর সাথে meeting চাইতে পারে। আমি একটা meeting request পাঠালাম। Seller এটা accept বা decline করবে।"

**করবেন:** Sign out।

---

## ধাপ ৪ — Seller (`dev.seller.a1`): buyer, meeting আর order-এর সিদ্ধান্ত

**করবেন:** Seller-এর পাশে **Sign in**। Home দেখান।

**বলবেন:**
"এখন আমি Seller। এখানে ১২টা tile। Seller buyer-দের সাথে কাজ করে, তাই এখানে stock, cashbook বা staff নেই।"

**করবেন:** **Inbox** → নতুন notification দেখান।

**বলবেন:**
"Inbox-এ দেখুন, customer-এর order আর meeting request-এর notification এসেছে। Notification-এ tap করলে সরাসরি সেই জিনিসটা খোলে।"

**করবেন:** Back → **Buyers** → একজন buyer → **Notes and follow-ups**-এ একটা note আর follow-up তারিখ → **Add note**।

**বলবেন:**
"এটা buyer-এর পেজ। এখানে buyer-এর তথ্য, তার order আর meeting আছে। আমি একটা note আর পরে কবে যোগাযোগ করব সেই তারিখ রাখলাম। 'Message' দিয়ে buyer-এর সাথে chat করা যায়, আর 'Create buyer login' দিয়ে buyer-এর জন্য account বানানো যায়।"

**করবেন:** Back → **Meetings** → customer-এর request-টা → **Accept**।

**বলবেন:**
"Customer-এর meeting request accept করলাম। একই সময়ে আমার অন্য meeting থাকলে অ্যাপ সতর্ক করত আর 'Accept anyway' অপশন দিত। Meeting-এর দিন এখান থেকে 'Join video call' দিয়ে video call করা যায়। শেষে 'Record the outcome'-এ ফলাফল লিখলে সেটা buyer-এর পেজে note হয়ে থাকে।"

**করবেন:** Back → **Orders to decide** → customer-এর order → **Confirm**।

**বলবেন:**
"এখন customer-এর order। Seller তিনটা কাজ করতে পারে: 'Confirm', 'Reject' কারণসহ, অথবা 'Change terms' দিয়ে দাম বা তারিখ বদলানোর প্রস্তাব। প্রস্তাব দিলে customer রাজি হলে তবেই order চূড়ান্ত হয়। আমি 'Confirm' চাপলাম। সাথে সাথে production job তৈরি হলো।

আরেকটা জিনিস স্যার: দুজন seller একসাথে একই order-এ সিদ্ধান্ত দিলে সার্ভার শুধু একটাই নেয়। আর একই বাটন দুইবার চাপলেও একবারই কাজ হয়।"

**করবেন:** Sign out।

---

## ধাপ ৫ — Operations Staff (`dev.ops.a`): production, পাঠানো আর safety inspection

**করবেন:** Operations Staff-এর পাশে **Sign in**। Home দেখান।

**বলবেন:**
"এখন আমি Operations Staff, মানে factory-র কর্মী। এখানে মাত্র ৫টা tile: Production, Stock, Messages, Inbox আর Safety।"

**করবেন:** **Production** → নতুন job → **Record progress**: Cutting বাছাই, pieces লিখে **Save progress**; তারপর Sewing, Finishing, Packing একইভাবে।

**বলবেন:**
"Seller confirm করায় এই production job তৈরি হয়েছে। Cutting, Sewing, Finishing, Packing, প্রতিটা ধাপে কয়টা piece হলো লিখে রাখছি। আগের ধাপের চেয়ে বেশি দিলে সার্ভার আটকে দেয়। যেমন sewing-এর চেয়ে বেশি finishing হতে পারে না।"

**করবেন:** **Dispatch** → pieces, Carrier, challan নম্বর → **Record dispatch**।

**বলবেন:**
"মাল তৈরি, এখন পাঠাচ্ছি। কয়টা piece, কোন carrier, challan নম্বর দিলাম। Stock থেকে কমে গেল, আর দুইবার চাপলেও একবারই কমে। Customer তার order-এ দেখতে পাবে কয়টা পেল আর কয়টা বাকি।"

**করবেন:** Home → **Safety** → **Inspect** → scan বাটন → মেশিনের QR label-এ camera ধরুন।

**বলবেন:**
"এখন safety অংশ। Factory-তে প্রতিটা মেশিনে, যেমন fire extinguisher বা electrical panel-এ, একটা QR label থাকে। Camera দিয়ে scan করলাম, আর সেই মেশিনের checklist খুলল। Barcode-ও পড়তে পারে। অন্য ব্যবসার বা ভুল QR হলে অ্যাপ পরিষ্কার বলে দেয় এটা আমাদের মেশিন না।"

**করবেন:** প্রশ্নগুলোতে Pass দিন, একটা critical প্রশ্নে **Fail**, **Add photo** দিয়ে ছবি, তারপর **Submit inspection**।

**বলবেন:**
"প্রতিটা প্রশ্নে Pass, Fail বা N/A দেওয়া যায়, ছবিও দেওয়া যায়। আমি একটা critical প্রশ্নে Fail দিলাম আর ছবি দিলাম। Submit করার সাথে সাথে সার্ভার নিজে থেকেই একটা critical hazard তৈরি করল, কারণ critical জিনিস fail মানে বিপদ।"

**করবেন (offline দেখানো):** ফোনের Wi-Fi বন্ধ → আরেকটা inspection করে **Submit inspection** → Home-এ **Not sent yet** tile দেখান → Wi-Fi চালু করে অপেক্ষা করুন, tile চলে যাবে।

**বলবেন:**
"Factory-র ভেতরে অনেক সময় নেট থাকে না। আমি Wi-Fi বন্ধ করে inspection জমা দিলাম। দেখুন, 'Not sent yet' লেখা, মানে এটা ফোনে জমা আছে। এখন Wi-Fi চালু করলাম, কয়েক সেকেন্ডের মধ্যে এটা নিজে নিজে সার্ভারে চলে গেল, আর সার্ভারে একবারই সেভ হলো।"

**করবেন:** Sign out।

---

## ধাপ ৬ — Business Holder (`dev.holder.a`): টাকা-পয়সা, stock, Excel আর hazard assign

**করবেন:** Holder A-এর পাশে **Sign in**। Home দেখান।

**বলবেন:**
"এখন আমি Business Holder, মানে একটা ব্যবসার মালিক। এখানে ১৬টা tile। Main Boss-এর মতোই, শুধু 'Businesses' নেই, কারণ তিনি শুধু নিজের ব্যবসা দেখেন।"

**করবেন:** **Orders** → সেই order → **Invoice delivered pieces** → **Issue invoice**।

**বলবেন:**
"যতগুলো piece পাঠানো হয়েছে, শুধু ততগুলোর invoice দেওয়া যায়। Invoice তৈরি হলো।"

**করবেন:** Home → **Invoices & payments** → **Payment received** → Buyer, Amount → **Record payment**।

**বলবেন:**
"Buyer টাকা দিলে 'Payment received' দিয়ে রেকর্ড করি। অগ্রিম টাকাও রাখা যায়, যেটা পরে invoice থেকে একবারই কাটা হয়। 'Export invoices to Excel' দিয়ে Excel ফাইলও বানানো যায়।"

**করবেন:** Home → **Cashbook & expenses** → **Capital or loan** → Owner contribution, Amount → **Record**। তারপর **Expenses** ট্যাব → **Expense** → **Record expense**। একটা এন্ট্রিতে **Reverse** দেখান।

**বলবেন:**
"এখানে মালিকের টাকা, loan আর খরচ রেকর্ড হয়। Loan বা মালিকের টাকা কখনো profit হিসেবে ধরা হয় না। ভুল এন্ট্রি মুছে ফেলা যায় না, 'Reverse' দিয়ে উল্টো এন্ট্রি দিতে হয়। তাই দুটোই দেখা যায়, আর হিসাব স্বচ্ছ থাকে।"

**করবেন:** Home → **Stock & purchasing** → **Stock** ট্যাব → একটা item → Movements দেখান → **Close**।

**বলবেন:**
"এখানে stock আর কেনাকাটা। Supplier-এর bill, মাল গ্রহণ, job-এ কাপড় দেওয়া, সব এখানে। কাপড় মিটার আর কেজিতে, জামা piece-এ হিসাব হয়, আর এগুলো কখনো মেশে না। প্রতিটা item-এর ঢোকা-বের হওয়ার পুরো ইতিহাস দেখা যায়।"

**করবেন:** Home → **Excel sheets** → একটা sheet খুলুন (অথবা **Upload .xlsx**) → Graph অংশে **Draw**।

**বলবেন:**
"Excel ফাইল upload করে column মিলিয়ে chart বানানো যায়, আর খরচ হিসেবে post করা যায়। ভুল row বাদ পড়ে কারণসহ, আর একই row দুইবার post হয় না।"

**করবেন:** Home → **Safety** → **Hazards** → Ops-এর তৈরি critical hazard → **Person responsible**-এ Ops বাছাই, **Due date** → assign।

**বলবেন:**
"এখন সেই hazard, যেটা inspection থেকে তৈরি হয়েছিল। Holder হিসেবে আমি এটা Operations-এর একজনকে দিলাম আর শেষ তারিখ দিলাম। ওই ব্যক্তি notification পাবেন।"

**করবেন:** Sign out।

---

## ধাপ ৭ — Hazard শেষ করা: Operations ঠিক করে, অন্যজন যাচাই করে

**করবেন:** আবার **Operations Staff** (`dev.ops.a`) → **Safety** → **Hazards** → **Assigned to me** → hazard → **What was done to fix it** লিখুন, **Take photo** → **Mark resolved** → Sign out।

**বলবেন:**
"Operations হিসেবে আবার ঢুকলাম। আমাকে দেওয়া hazard-টা ঠিক করে কী করেছি লিখলাম আর ছবি দিলাম। Critical বা High hazard-এ ছবি দেওয়া বাধ্যতামূলক। 'Mark resolved' চাপলাম।"

**করবেন:** **Safety verifier** (`dev.safety.a`) → **Safety** → **Hazards** → hazard → **Verify and close** → **History** দেখান।

**বলবেন:**
"এখন অন্য একজন, যার verify করার অনুমতি আছে, যাচাই করছেন। ঠিক থাকলে 'Verify and close', না থাকলে 'Return: not fixed' দিয়ে ফেরত পাঠানো যায়। নিয়ম হলো, যে ঠিক করেছে সে নিজে verify করতে পারবে না, সার্ভার আটকে দেয়। History-তে দেখুন, Reported, Assigned, Resolved, Verified, চারটা ধাপই কে কখন করেছে লেখা আছে।"

**করবেন:** Sign out।

---

## ধাপ ৮ — আবার Main Boss (`dev.boss`): সব হিসাব এক জায়গায়

**করবেন:** Main Boss → **Company dashboard** → From/To আর ব্যবসা filter → কোনো একটা সংখ্যায় tap।

**বলবেন:**
"শেষে আবার Main Boss। Company dashboard-এ দেখুন, এইমাত্র যে order, invoice আর payment হলো, সেগুলো এখানে হিসাবে চলে এসেছে: কত বিক্রি, কত টাকা এসেছে, buyer-দের কাছে কত বাকি, খরচ আর profit। ব্যবসা আর তারিখ দিয়ে filter করা যায়। যেকোনো সংখ্যায় tap করলে তার পেছনের সব record দেখা যায়। খরচ জানা না থাকলে অ্যাপ ভুল করে 0 দেখায় না, 'Not available' দেখায়।"

**করবেন:** **Messages** → একটা conversation → মেসেজ লিখে Send → উপরের voice/video call icon দেখান।

**বলবেন:**
"সব role-এর জন্য chat আছে। Buyer-seller chat আর staff-দের আলাদা team chat। ছবি পাঠানো যায়, মেসেজ পড়া হয়েছে কিনা দেখা যায়, voice আর video call করা যায়। নেট না থাকলে মেসেজ জমা থাকে, নেট ফিরলে যায়।"

**করবেন:** **Inbox** → **Notification settings** (উপরের icon) দেখান।

**বলবেন:**
"সব notification Inbox-এ আসে, আর কোন ধরনের notification চাই সেটা এখান থেকে বাছাই করা যায়।"

---

## ধাপ ৯ — শেষ কথা (যেকোনো স্ক্রিনে থেকে বলবেন)

**বলবেন:**
"স্যার, ভেতরে অ্যাপটা এভাবে কাজ করে: ফোনের অ্যাপ Kotlin আর Jetpack Compose দিয়ে বানানো। সার্ভার Python-এর Django দিয়ে, ডেটা থাকে PostgreSQL ডেটাবেসে। Live মেসেজ আর notification আসে WebSocket দিয়ে, আর video call হয় LiveKit দিয়ে। নেট না থাকলে ফোনের ছোট ডেটাবেসে কাজ জমা থাকে, পরে নিজে নিজে সার্ভারে যায়।

টেস্টিং: সার্ভারে ৫০টা আর অ্যাপে ৩১টা automated test আছে, সব pass করেছে। আমার নিজের Redmi Note 13 ফোনে প্রতিটা role দিয়ে টেস্ট করেছি, ১৭টা সমস্যা পেয়েছি আর ঠিক করেছি। যেমন camera permission না দিলে অ্যাপ বন্ধ হয়ে যেত, আর একটা bug-এ অ্যাপ 'Recorded' বলত কিন্তু সার্ভারে সেভ হতো না।

কিছু জিনিস এখনো বাকি আছে। অ্যাপ বন্ধ থাকলে phone notification পেতে Firebase setup লাগবে। Mobile data দিয়ে call করতে আসল production server লাগবে। Purchasing অংশটা automated test দিয়ে পরীক্ষা করা, ফোনে পুরোপুরি না। আর live location ও indoor navigation চেষ্টা করেছিলাম, কিন্তু আসল ফোনে ঠিকমতো কাজ না করায় final অ্যাপে রাখিনি।

এই প্রজেক্টে আমি মূলত Claude ব্যবহার করেছি code লেখা আর সমস্যা সমাধানে, আর মাঝে মাঝে ChatGPT দিয়ে prompt ভালো করেছি আর error বুঝেছি। আমার সব prompt আর AI declaration GitHub-এর Doc ফোল্ডারে আছে।

ধন্যবাদ স্যার।"

---

### ছোট টিপস
- ভিডিও খুব লম্বা হলে প্রতিটা ধাপ আলাদা clip করে রেকর্ড করুন।
- কোনো বাটন খুঁজে না পেলে [App_Button_Guide_Bangla.md](App_Button_Guide_Bangla.md) দেখুন। সেখানে প্রতিটা স্ক্রিনের প্রতিটা বাটন লেখা আছে।
- Sign in পেজের demo password গুলো শুধু আপনার Mac-এর development সার্ভারে কাজ করে, তাই ভিডিওতে দেখা গেলে সমস্যা নেই।
