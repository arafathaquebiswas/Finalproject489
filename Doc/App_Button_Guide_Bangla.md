# SafeStitch Business — প্রতিটা স্ক্রিন আর বাটন কী করে (বাংলা গাইড)

ভিডিও রেকর্ড আর ভাইভার সময় স্যারকে দেখানোর জন্য। বাটনের নাম ইংরেজিতে, অ্যাপে যেভাবে লেখা থাকে ঠিক সেভাবেই।
প্রতিটা লাইনে আছে: **বাটন বা জায়গা** → চাপলে কী হয়। প্রতিটা অংশের শুরুতে লেখা আছে কোন role দিয়ে sign in করে দেখাবেন।

---

## ০. কোন role কোন tile দেখে (Home স্ক্রিন)

| Home tile | Main Boss | Business Holder | Seller | Operations Staff | Customer |
|---|---|---|---|---|---|
| Company dashboard / Dashboard | ✓ | ✓ | ✓ | | |
| Orders, Orders to decide | ✓ | ✓ | ✓ | | My orders ✓ |
| Buyers, Meetings | ✓ | ✓ | ✓ | | Meetings ✓ |
| Catalogue | ✓ | ✓ | ✓ | | ✓ |
| Production | ✓ | ✓ | ✓ | ✓ | |
| Stock & purchasing | ✓ | ✓ | | ✓ | |
| Invoices & payments | ✓ | ✓ | ✓ | | Invoices & statement ✓ |
| Cashbook & expenses | ✓ | ✓ | | | |
| Excel sheets | ✓ | ✓ | ✓ | | |
| Messages, Inbox | ✓ | ✓ | ✓ | ✓ | ✓ |
| Safety | ✓ | ✓ | ✓ (শুধু রিপোর্ট) | ✓ | |
| Staff & roles, Audit log | ✓ | ✓ | | | |
| Businesses | ✓ | | | | |
| **মোট tile** | **১৭** | **১৬** | **১২** | **৫** | **৬** |

"Not sent yet" tile সবার জন্য, কিন্তু শুধু তখনই দেখায় যখন নেট না থাকায় কিছু পাঠানো বাকি থাকে।

**স্যারকে বলবেন:** কে কী করতে পারবে, সেটা শুধু অ্যাপে tile লুকিয়ে করা হয় না। **সার্ভার প্রতিটা request-এ permission চেক করে**, তাই অন্য ব্যবসার ডেটা কেউ চাইলেও পাবে না।

**Demo account:** Main Boss = `dev.boss` · Holder = `dev.holder.a` · Seller = `dev.seller.a1` · Operations = `dev.ops.a` · Safety verifier = `dev.safety.a` · Customer = `dev.buyer.a`

---

## ১. Sign in, সার্ভার আর প্রথমবার setup

### Sign in স্ক্রিন (অ্যাপ খুললেই)
- **Username / Password** → নিজের নাম আর পাসওয়ার্ড লিখে **Sign in** চাপলে Home খোলে।
- **Demo accounts** লিস্টে যেকোনো role-এর পাশে **Sign in** → সেই role দিয়ে সাথে সাথে ঢুকে যায়। এটা শুধু debug build-এ দেখায়, আসল অ্যাপে দেখায় না।
- **Server settings** → সার্ভারের ঠিকানা বদলানোর পেজ খোলে।
- **Try again** → সার্ভারে পৌঁছাতে না পারলে দেখায়; চাপলে আবার চেষ্টা করে।
- **Set up the company (first run)** → সার্ভারে কোনো কোম্পানি না থাকলেই শুধু দেখায় (একদম প্রথমবার)।

### Server settings
- **Address** → সার্ভারের ঠিকানা, যেমন `http://192.168.0.17:8000`।
- **Test and save** → সার্ভারের সাথে যোগাযোগ পরীক্ষা করে; ঠিক থাকলে "Connected." দেখায় আর ঠিকানাটা সেভ করে।
- **Back to sign in** → Sign in পেজে ফেরত।

### Set up the company (first run)
- Company name, Reporting currency (যেমন BDT), Time zone, Your name, Main Boss username, Password দুইবার লিখে **Create company and sign in** → কোম্পানি আর Main Boss account তৈরি হয়, সরাসরি Home খোলে। এরপর এই অপশন আর আসে না।

### Change password
- নতুন account-এ প্রথমবার ঢুকলে এটা নিজে থেকেই আসে (temporary password বদলাতে হয়)।
- **New password**, **Repeat the new password** → **Change password** চাপলে বদলে যায়, Home খোলে।
- **Sign out** → বদল না করে বের হয়ে যায়।

---

## ২. Home, Account, Inbox (সব role)

### Home
- প্রতিটা **tile** চাপলে সেই অংশ খোলে। tile-এর কোণায় লাল সংখ্যা = না-পড়া মেসেজ বা notification।
- উপরে ছোট লেখায় থাকে কোন ব্যবসায় কোন role। Customer হলে লেখা থাকে "Buying as …"।
- নেট না থাকলে হলুদ লেখা: "Offline: changes you make are kept and sent when the connection returns."
- উপরে ডানে **Account icon** → Account পেজ।

### Account
- নাম, username, role, কোম্পানি, currency, সার্ভারের ঠিকানা আর কোন ব্যবসায় কোন role দেখায়।
- **Change password** → পাসওয়ার্ড বদলানোর পেজ।
- **Notification settings** → কোন ধরনের notification চাই তা বাছাই।
- **Not sent yet (n)** বা **Nothing waiting to be sent** → নেট না থাকায় জমে থাকা কাজের লিস্ট।
- **Sign out** → নিশ্চিত করতে বলে; চাপলে বের হয়ে যায়। ফোনে রাখা drafts থেকে যায়।
- **Sign out and remove my data from this phone** → shared ফোনের জন্য; এই account-এর drafts, ছবি আর না-পাঠানো কাজ ফোন থেকে মুছে বের হয়। না-পাঠানো কিছু থাকলে সতর্ক করে।

### Notification settings
- প্রতিটা ধরনের (Orders, Meetings, Messages, Calls, Hazards ইত্যাদি) জন্য switch। বন্ধ করলে সেই ধরনের notification আর Inbox-এ আসে না; চালু করলে আবার আসে।
- নিচে লেখা থাকে phone push এই সার্ভারে চালু নেই (Firebase লাগবে)। অ্যাপ খোলা থাকলে notification ঠিকই আসে।

### Inbox
- **All / Unread** → সব, অথবা শুধু না-পড়াগুলো।
- কোনো notification **tap** → সরাসরি সেই জিনিস খোলে: order, মেসেজ, meeting, hazard, production job, inspection বা invoice।
- **Mark all read** (উপরের icon) → সব পড়া হয়েছে চিহ্ন দেয়।
- **Notification settings** (উপরের icon) → সেটিং পেজ।
- **Older** → আরও পুরনো notification লোড করে।

### Not sent yet (offline queue)
- নেট না থাকায় যা পাঠানো হয়নি (মেসেজ, inspection, hazard) তার লিস্ট। প্রতিটায় লেখা থাকে **Waiting** অথবা **Refused** (সার্ভার কেন নেয়নি, তার কারণসহ)।
- **Send now** (উপরের icon) → এখনই পাঠানোর চেষ্টা করে।
- **Try again** → এই একটা আবার পাঠায়। **Discard** → এটা বাদ দেয়।

---

## ৩. কোম্পানি চালানো (Main Boss, Business Holder)

### Businesses (শুধু Main Boss)
- সব ব্যবসার লিস্ট (যেমন ALP, BRV)।
- **Add a business** → **Business name** আর **Short code** দিয়ে **Add business** চাপলে নতুন ব্যবসা যোগ হয়।

### Staff & roles
- উপরে ব্যবসা বাছাই করলে সেই ব্যবসার লোকজন দেখায়; প্রত্যেকের role আর অবস্থা লেখা থাকে।
- **Add** → নতুন বা পুরনো কোনো ব্যক্তিকে role দেওয়া: **Business**, **Role** (Holder, Seller, Operations), পুরনো ব্যক্তি হলে **Person**, নতুন হলে **Username**, **Full name**, **Phone**। সেভ করলে একটা **Temporary password** দেখায়; **Copy password** দিয়ে কপি করে কর্মীকে দেন। কর্মী প্রথমবার ঢুকলে নিজের পাসওয়ার্ড বানায়।
- কোনো ব্যক্তিকে **tap** করলে:
  - **Can verify fixed hazards** switch → এই ব্যক্তি hazard ঠিক হয়েছে কিনা যাচাই করতে পারবে।
  - **Can post Excel rows** switch → Excel-এর row খরচ হিসেবে post করতে পারবে।
  - **Remove this role** → এই role সরিয়ে দেয়।
  - **Reset password** → নতুন temporary password দেখায়।
  - **Close** → বন্ধ।
- role বদলানোর আলাদা বাটন নেই: পুরনোটা সরিয়ে নতুনটা যোগ করতে হয়।

### Audit log
- কে, কখন, কী করেছে তার লিস্ট। কিছুই মুছে ফেলা যায় না।
- উপরের chip দিয়ে filter: **All, Order decisions, Roles, Cash & corrections, Sales, Purchasing, Imports, Exports, Hazards**।

---

## ৪. Buyers আর Meetings (Seller দেখাবেন; Customer অংশটা Customer দিয়ে)

### Buyers
- **Search name, contact or email** → buyer খোঁজা।
- **All buyers / Assigned to me** → সব buyer, অথবা শুধু আমার দায়িত্বের buyer।
- **New buyer** (নিচে ডানে) → নতুন buyer ফর্ম।
- কোনো buyer **tap** → সেই buyer-এর পেজ।

### New buyer
- Company name, Contact person, Email, Phone, Country, Address → **Save buyer** চাপলে buyer তৈরি হয়ে তার পেজ খোলে।

### Buyer পেজ
- **Status** (যেমন lead, active) আর **Assigned seller** → বদলানো যায়।
- **Message** → এই buyer-এর সাথে chat খোলে।
- **Book meeting** → এই buyer-এর সাথে meeting book করার ফর্ম।
- **Statement of account** → buyer-এর হিসাব: invoice, payment, বাকি।
- **Notes and follow-ups** → **New note** আর **Follow up on** (তারিখ) লিখে **Add note**। পরে কী করতে হবে মনে রাখার জন্য।
- **Orders** আর **Meetings** লিস্ট → tap করলে সেই order বা meeting খোলে।
- **Buyer's sign-in** → **New username**, **Person's name** দিয়ে **Create buyer login** চাপলে buyer-এর জন্য login তৈরি হয় আর temporary password দেখায়।

### Meetings
- **Upcoming / All** → আসন্ন, অথবা সব meeting।
- **Book** (staff) বা **Request** (customer), নিচে ডানে → নতুন meeting।
- কোনো meeting **tap** → meeting পেজ।

### Book a meeting / Request a meeting
- Staff বাছাই করে **Buyer**; Customer বাছাই করে **Seller**। তারপর Title, Agenda, Place, Date, Start time, সময়ের দৈর্ঘ্য (**30 min · 45 min · 1 hour · 1½ hours · 2 hours**), **Reminder before (minutes)**।
- **Colleagues to invite** (staff) → সহকর্মীদের টিক দিয়ে ডাকা যায়।
- সেভ করলে meeting তৈরি হয়ে তার পেজ খোলে।
- একই সময়ে অন্য meeting থাকলে **Already booked at this time** লিস্ট দেখায়; তবুও করতে চাইলে **Book anyway**।

### Meeting পেজ
- **People** → কে কে আছে আর কে কী উত্তর দিয়েছে।
- **I'll attend / Can't attend** (যাদের ডাকা হয়েছে) → উত্তর দেয়; আয়োজক notification পায়।
- **Accept / Decline** (customer-এর request-এ seller) → গ্রহণ বা বাতিল; Decline করলে কারণ লিখতে হয়, customer সেটা দেখে।
- **Accept anyway** → সময়ে clash থাকলেও গ্রহণ করে।
- **Join video call** → meeting-এর video call শুরু বা যোগ দেয়।
- **Change time** (শুধু seller পক্ষ) → **New time**: Date, Start time, দৈর্ঘ্য → **Save new time**। clash হলে কার সাথে clash তা দেখায়, আর **Move anyway** দিয়ে তবুও সরানো যায়। একই সময় দিলে সার্ভার বলে "This is already the meeting's time."
- **Cancel meeting** → কারণ লিখে বাতিল; অন্যরা notification পায়।
- **Record the outcome** → **Decision or outcome**, **Next step**, **Next step by** লিখে **Mark completed**। এটা buyer-এর পেজে note হিসেবে জমা হয়।
- **Order …** → meeting-এর সাথে যুক্ত order খোলে।

---

## ৫. Catalogue আর Orders

### Catalogue (Customer আর staff)
- **Search style or name** → জামা খোঁজা।
- **New style** (যারা catalogue চালায়) → নতুন জামার ধরন যোগ।
- **New order** → order দেওয়ার ফর্ম।
- কোনো style **tap** → style পেজ।

### New style
- Style code, Name, Category (polo, denim, jacket), Description, Sizes (কমা দিয়ে), Colours (কমা দিয়ে), Base price per piece।
- **Take photo / Choose photo** → নমুনার ছবি। **Add to catalogue** → style তৈরি হয়ে তার পেজ খোলে।

### Style পেজ
- **Order this style** (Customer) → এই style দিয়ে order ফর্ম খোলে।
- **Manage** → **New base price** লিখে **Save price** (staff) → দাম বদলায়।

### Orders (Customer-এর কাছে নাম "My orders")
- Filter: **All · Waiting for seller · Waiting for buyer · Confirmed · Closed**।
- **Search order number or buyer**।
- **New order** (Customer) → order ফর্ম। কোনো order **tap** → order পেজ।
- "Orders to decide" tile → শুধু seller-এর সিদ্ধান্তের অপেক্ষায় থাকা order দেখায়।

### New order (Customer)
- ব্যবসা বাছাই করুন, তারপর প্রতিটা line-এ **Style**, **Pieces** (size আর রং অনুযায়ী), **Price per piece**। **Add a line / Remove line** দিয়ে line যোগ বা বাদ।
- **Delivery date**, **Specification** (কাপড়, GSM, label, packing), **Note to the seller**।
- **Place order** → order তৈরি হয়ে তার পেজ খোলে; seller notification পায়।

### Order পেজ
- **Seller-এর বাটন:**
  - **Confirm** → order নিশ্চিত; সাথে সাথে production job তৈরি হয়, Holder notification পায়।
  - **Reject** → কারণ লিখে বাতিল।
  - **Change terms** → দাম, পরিমাণ বা তারিখ বদলানোর প্রস্তাব। Customer রাজি না হওয়া পর্যন্ত order চূড়ান্ত হয় না।
- **Customer-এর বাটন** (নতুন প্রস্তাব এলে):
  - **Agree** → রাজি।
  - **Decline** → কারণ লিখে অস্বীকার।
  - **Counter** → নিজের পাল্টা প্রস্তাব।
- **Cancel order** → কারণ লিখে order বাতিল।
- **Message** → এই order নিয়ে chat খোলে। **Request meeting** (Customer) → এই order-এর জন্য meeting request।
- **Production and delivery** অংশ:
  - **Production job …** → job পেজ।
  - **Dispatch** → মাল পাঠানোর ফর্ম।
  - **Record return** → ফেরত আসা মাল রেকর্ড।
- **Profitability** (staff) → এই order-এর বিক্রি, খরচ আর লাভ। খরচ জানা না থাকলে 0 না লিখে "Not available" দেখায়।
- **Invoicing and payment** → **Invoice delivered pieces** (deliver করা piece-এর invoice); invoice-এ tap করলে invoice খোলে।
- **স্যারকে বলবেন:** দুইজন seller একসাথে সিদ্ধান্ত দিলে সার্ভার শুধু একটাই নেয়; অন্যজন দেখে কে আগে সিদ্ধান্ত দিয়েছে। একই বাটন দুইবার চাপলেও একবারই হয়।

### Change terms / Counter-offer
- প্রতিটা line-এর **Pieces**, **Price**, line বাদ, **Delivery date** বদলে পাঠালে অন্য পক্ষ notification পায়।

---

## ৬. Production, Purchasing আর Stock (Operations Staff আর Holder)

### Production
- Filter: **In progress · Packed · All** আর **All jobs · Assigned to me**।
- কোনো job **tap** → job পেজ।

### Production job
- **Responsible** → কে দায়িত্বে, বাছাই করা যায়।
- **Lines** → প্রতিটা style, size আর রঙে কোন ধাপে কত piece হয়েছে।
- **Record progress** → **Line** আর ধাপ (**Cutting · Sewing · Finishing · Packing**) বাছাই, **Pieces completed at this stage**, **Note** → **Save progress**। আগের ধাপের চেয়ে বেশি দিলে সার্ভার আটকে দেয় (যেমন sewing-এর বেশি finishing হয় না)।
- **Issue materials** → এই job-এ কাপড় বা মাল দেওয়ার ফর্ম।
- **Dispatch** → মাল পাঠানোর ফর্ম।
- **Open the order** → order পেজ।
- **Recent entries** → সাম্প্রতিক কাজের ইতিহাস।

### Dispatch
- **Pieces to dispatch** (প্রতিটা line-এ), **Carrier**, **Tracking or challan number**, **Dispatched on**, **Note** → **Record dispatch**। Stock কমে (একবারই, দুইবার চাপলেও না) আর customer দেখে কত piece পাঠানো হয়েছে আর কত বাকি।

### Record a return
- **Pieces returned**, **Reason**, **Returned on** → **Record return**। ফেরত মাল রেকর্ড হয়; পরে এর জন্য credit note দেওয়া যায়।

### Stock & purchasing
- **Stock** ট্যাব → কোন জিনিস কত আছে; filter **All · Fabric · Trims · Packaging · Finished**। কোনো item-এ tap করলে **Movements** (ঢোকা-বের হওয়ার ইতিহাস); **Close** দিয়ে বন্ধ।
- **Supplier bills · Payments** ট্যাব → bill (**Unpaid · All**) আর পরিশোধের লিস্ট; bill-এ tap করলে bill পেজ।
- **Goods in · Issued to jobs** ট্যাব → কী মাল এসেছে আর কোন job-এ দেওয়া হয়েছে।
- **Items & suppliers** ট্যাব:
  - **Add item** → Item code, Name, ধরন (**Fabric · Trim · Packaging**), একক (**Metres · Kilograms · Pieces**)।
  - **Add supplier** → Supplier name, Phone।
  - **Add location** → গুদামের নাম।
- বাটন: **Record bill**, **Pay supplier**, **Receive goods**, **Issue to job** → নিচের ফর্মগুলো খোলে।
- **স্যারকে বলবেন:** মিটার, কেজি আর piece কখনো মেশে না। ভুল একক দিলে সার্ভার আটকে দেয়। দাম হিসাব হয় weighted average cost দিয়ে।

### Record supplier bill
- **Supplier**, **Supplier's bill number**, **Bill date**, **Due date**, **Note**, প্রতিটা line-এ **Item**, **Quantity**, একক দাম (**Add a line / Remove**) → **Save bill** → bill পেজ খোলে।

### Supplier bill পেজ
- **Lines**, **Payments** আর বাকি টাকা দেখায়। **Pay this supplier** → পরিশোধের ফর্ম।

### Receive goods
- **Into store**, **Against supplier bill (optional)**, **Supplier (optional)**, **Received on**, **Note**, line গুলো → **Record goods received** → stock বাড়ে।

### Issue materials to a job
- **Production job**, **From store**, **Issued on**, line গুলো → **Issue materials** → stock কমে, আর খরচ ওই order-এ যোগ হয় (profit হিসাবে কাজে লাগে)।

### Pay a supplier
- **Supplier**, **Bill (optional)**, **Amount**, **Paid on**, **Method**, **Reference** → **Record payment** → supplier-এর বাকি কমে।

---

## ৭. Invoice, Payment আর Cash (Holder; invoice-এর অংশ Seller-ও পারে)

### Invoices & payments (Customer-এর কাছে নাম "Invoices & statement")
- **Invoices · Payments** ট্যাব আর **All · Unpaid** filter।
- **Payment received** → টাকা পাওয়া রেকর্ড।
- **Statement · ALP** (প্রতিটা ব্যবসার জন্য) → হিসাবের বিবরণ।
- **Export invoices to Excel** (উপরের icon) → .xlsx ফাইল বানায় আর share করার অপশন খোলে।
- কোনো invoice **tap** → invoice পেজ।

### Invoice delivered pieces
- **Pieces to invoice** (শুধু deliver হওয়া পর্যন্ত), **Invoice date**, **Due date**, **Note** → **Issue invoice** → invoice তৈরি হয়ে তার পেজ খোলে।

### Invoice পেজ
- **Payments applied**, **Credit notes**, বাকি টাকা দেখায়।
- **Open order …** → order পেজ।
- **Issue a credit note** → ফেরত বা ছাড়ের জন্য **pieces to credit** অথবা **Or an amount**, **Reason** দিয়ে **Issue credit note**।

### Payment received
- **Buyer**, ধরন (**Payment** অথবা **Deposit / advance**), **Invoice (optional)**, **Amount**, **Received on**, **Method**, **Reference** → **Record payment**। আগাম টাকা পরে invoice-এ একবারই কাটা হয়।

### Statement of account
- একজন buyer বা পুরো ব্যবসার invoice, payment আর credit note তারিখ অনুযায়ী, আর বাকি কত।

### Cashbook & expenses
- ব্যবসা বাছাই, **From / To** তারিখ।
- **Capital and cash** → মালিকের টাকা, loan আর হাতে কত cash আছে।
- **Cashbook · Expenses** ট্যাব।
- **Capital or loan** (Cashbook ট্যাবে) বা **Expense** (Expenses ট্যাবে) বাটন → নতুন এন্ট্রি।
- কোনো এন্ট্রিতে **Reverse** → নিশ্চিত করতে বলে ("Reverse this entry?"); উল্টো এন্ট্রি দিয়ে বাতিল হয়। আসলটা মোছে না, দুটোই দেখা যায়।
- **Export expenses to Excel** (উপরের icon)।

### Capital or loan
- **Type**: Owner contribution, Partner contribution, Owner withdrawal, Loan received, Loan repayment → **Amount**, **Date**, **Owner, partner or lender**, **Description** → **Record**।
- **স্যারকে বলবেন:** loan বা মালিকের টাকা কখনো profit হিসেবে ধরা হয় না।

### Expense
- **Operating expense** (ভাড়া, বেতন) অথবা **Direct cost of an order** (তখন **Order** বাছাই) → **Category**, **Description**, **Amount**, **Date** → **Record expense**।

---

## ৮. Messages আর Calls (সব role)

### Messages
- **All · Buyers · Team** filter।
- **Message a business** (Customer) → কোনো ব্যবসার সাথে chat শুরু।
- **Team chat** (staff) → নতুন team conversation।
- কোনো conversation **tap** → chat খোলে।

### Team conversation
- ব্যবসা, **Name of the conversation**, **Members** টিক দিয়ে → **Start**। একজনকে টিক দিলে সেটা সরাসরি এক-একের chat হয়। Buyer কখনো team chat দেখে না।

### Conversation (chat)
- নিচে লিখে **Send** → মেসেজ যায়; পড়া হলে চিহ্ন দেখায়, অন্যজন লিখলে "typing" দেখায়।
- **Attach a photo** → **Take photo** বা **Choose photo** দিয়ে ছবি পাঠানো।
- **Voice call / Video call** (উপরের icon) → কল শুরু; সবাইকে রিং করে।
- **People in this conversation** → সদস্যদের লিস্ট; **Add** দিয়ে নতুন সদস্য, **Leave** দিয়ে বের হওয়া।
- নেট না থাকলে মেসেজ "Waiting to send" হয়ে থাকে, নেট ফিরলে যায়। না গেলে **Retry** বা **Delete**।
- **Earlier messages** → পুরনো মেসেজ লোড।

### Incoming call (যেকোনো স্ক্রিনের উপরে আসে)
- **Answer** → কল স্ক্রিন খোলে। **Decline** → কল বাতিল; কলকারী দেখে "missed"।

### Voice or video call স্ক্রিন
- Mute, camera on/off, **Switch camera** (সামনে/পেছনে), hang up। শেষ করলে সবার জন্য কল শেষ হয়।

---

## ৯. Dashboard আর Excel

### Dashboard (Main Boss-এর কাছে "Company dashboard")
- **From / To** তারিখ আর ব্যবসা filter (Boss সব ব্যবসা বা একটা বেছে নিতে পারে)।
- উপরে বিক্রি, collection, buyer-দের কাছে বাকি, খরচ, profit। যেকোনো **সংখ্যায় tap** → সেই সংখ্যার পেছনের record লিস্ট খোলে ("Records behind a figure")।
- **By business**, **By month** chart, **Units sold**, **Pieces delivered**, **By style · By buyer**, **Owed by buyers**, **Capital and loans at month end**।
- **Safety** অংশ → **Overdue and critical hazards** বাটন।
- **Export dashboard workbook** (উপরের icon) → Boss-এর জন্য প্রতিটা ব্যবসার আলাদা sheet সহ Excel।
- উপরে "Figures as of …" লেখা থাকে, মানে কখনকার হিসাব।

### Excel sheets
- **Upload .xlsx** → ফোন থেকে Excel ফাইল বাছাই করে upload; তারপর sheet পেজ খোলে। একই ফাইল আগে upload হয়ে থাকলে সতর্ক করে।
- **Uploaded sheets · Import history** ট্যাব; কোনো sheet-এ tap করলে তার পেজ।

### Excel sheet পেজ (ধাপে ধাপে)
1. **Choose the sheet** → **Sheet**, **Row that holds the column names** → **Read this sheet** → ফাইল পড়ে।
2. **What was read** → কোন column কী (তারিখ, সংখ্যা, লেখা); **Row problems** → কোন row-তে সমস্যা।
3. **Graph** → **Group by**, **Total · Average · Count rows**, **Value**, **Day · Month · Quarter · Year** → **Draw** → chart আঁকে।
4. **Sales and profit from this sheet** → Date, Sales, Cost, Expenses column বাছাই করে **Show**।
5. **Post as operating expenses** → **Amount**, **Category**, **Description**, **Row ID column** → **Post…** → row গুলো খরচ হিসেবে হিসাবে যায় (শুধু যাদের permission আছে)। ভুল row বাদ পড়ে, কারণসহ। আবার post করলে কিছুই দুইবার যায় না।
- **Export as .xlsx** (icon) → ফাইল ডাউনলোড।
- **Delete this sheet** (icon) → নিশ্চিত করে মুছে দেয়। post করা হয়ে গেলে এই বাটন আর দেখায় না, কারণ sheet-টা import-এর রেকর্ড হিসেবে থাকে।

---

## ১০. Safety: Inspection আর Hazard (Operations Staff, Holder, verifier)

### Safety
- চারটা ট্যাব: **Inspect · Hazards · Equipment · Inspections** (seller শুধু hazard দেখে)।
- **Report hazard** (নিচে ডানে) → hazard রিপোর্ট ফর্ম।
- **Inspect** ট্যাব:
  - Scan বাটন → camera খোলে, মেশিনের **QR label বা barcode** scan করে। মেশিন পেলে checklist খোলে।
  - **Stop scanning** → camera বন্ধ।
  - **Allow the camera in Settings** → camera permission চিরতরে বন্ধ করা থাকলে দেখায়; ফোনের Settings-এ নিয়ে যায়।
  - **Or type the equipment code, such as FE-012** → হাতে code লিখে **Start inspection**।
  - **Unfinished inspections on this phone** → অসম্পূর্ণ inspection; tap করলে যেখানে ছিলেন সেখান থেকে চালু হয়।
  - ভুল কোড হলে বার্তা দেখায়: অন্য ব্যবসার কোড হলে "No equipment with this code in your businesses.", আর ওয়েবসাইটের QR হলে "This is not a SafeStitch equipment label or code."
  - নেট না থাকলেও ফোনে সেভ করা লিস্ট থেকে মেশিন খুঁজে পায়।
- **Hazards** ট্যাব → **Open hazards, Assigned to me, Reported by me, Overdue and critical, Waiting for verification, Closed**।
- **Equipment** ট্যাব → মেশিনের লিস্ট; **Add equipment** (Holder/Boss) → **Fire safety · Electrical**, **Code on the label**, **Name**, **Where it is** → **Add**।
- **Inspections** ট্যাব → আগের inspection; tap করলে বিস্তারিত।

### Inspection (পূরণ করা)
- প্রতিটা প্রশ্নে **Pass · Fail · N/A** আর note।
- **Add photo / Remove photo** → প্রমাণের ছবি।
- **General notes** → সাধারণ মন্তব্য।
- **Submit inspection** → জমা দেয়। নেট না থাকলে "Not sent yet"-এ জমা থাকে, নেট ফিরলে নিজে যায় আর সার্ভারে একবারই সেভ হয়।
- **Discard this inspection** → নিশ্চিত করে বাদ দেয়।
- কোনো **critical** প্রশ্নে Fail দিলে সার্ভার নিজে থেকেই একটা critical hazard তৈরি করে।
- অ্যাপ বন্ধ হলে বা ফোন restart হলেও draft হারায় না।

### Inspection (জমা দেওয়া)
- **Answers** → সব উত্তর আর ছবি। **Hazards raised** → এই inspection থেকে তৈরি hazard; tap করলে সেটা খোলে।

### Equipment পেজ
- **Inspect now** → এই মেশিনের inspection শুরু।
- **Report hazard** → এই মেশিনের hazard রিপোর্ট।
- **QR label** + **Print label** → ফোনের print স্ক্রিন খোলে; printer-এ দেওয়া যায় বা PDF সেভ করা যায় (A4 বেছে নিন)।
- **Edit details** → **Name**, **Where it is** বদলে **Save**।
- **Recent inspections** → tap করলে সেই inspection। **All open hazards** → এই মেশিনের খোলা hazard।

### Hazards লিস্ট
- Filter: **Open · Assigned to me · Reported by me · Overdue · Critical · To verify · Closed · All**।
- **Report** → নতুন hazard; কোনো hazard **tap** → hazard পেজ।

### Report a hazard
- **What is the hazard**, **Where is it**, গুরুত্ব **Low · Medium · High · Critical**, **Details**, **Take photo / Choose photo / Remove** → **Report hazard**। নম্বর তৈরি হয় (যেমন ALP-HZ-00003); critical হলে দায়িত্বপ্রাপ্তরা সাথে সাথে notification পায়। নেট না থাকলে পরে যায়।

### Hazard পেজ (ধাপ: Reported → Assigned → Resolved → Verified)
- **Equipment …** / **Raised by an inspection** → যুক্ত মেশিন বা inspection খোলে।
- **Assign** (Holder/Boss): **Person responsible** আর **Due date** → দায়িত্ব দেয়; সেই ব্যক্তি notification পায়।
- **Resolve** (দায়িত্বপ্রাপ্ত ব্যক্তি): **What was done to fix it**, ছবি (High/Critical-এ ছবি বাধ্যতামূলক) → **Mark resolved**।
- **Verify the fix** (verify permission আছে এমন অন্য কেউ):
  - **Verify and close** → hazard বন্ধ।
  - **Return: not fixed** → note লিখে ফেরত পাঠায়, আবার কাজ করতে হয়।
- **History** → প্রতিটা ধাপ কে, কখন করেছে।
- **স্যারকে বলবেন:** যে ঠিক করেছে, সে নিজে verify করতে পারে না। সার্ভার আটকে দেয় (403)।

### Overdue and critical
- **Overdue** (সময় পার হয়ে গেছে) আর **Critical and still open** hazard; tap করলে hazard খোলে।

---

## ১১. পুরো একটা কাজের ধারা (ভিডিওতে ধারাবাহিকভাবে দেখানোর জন্য)

1. **Customer** (`dev.buyer.a`): Catalogue → style → **Order this style** → line পূরণ → **Place order**।
2. **Seller** (`dev.seller.a1`): Orders to decide → order → **Confirm** → production job তৈরি হয়।
3. **Operations** (`dev.ops.a`): Production → job → Cutting, Sewing, Finishing, Packing **Save progress** → **Dispatch** → **Record dispatch**।
4. **Holder** (`dev.holder.a`): Order → **Invoice delivered pieces** → **Issue invoice** → Invoices → **Payment received** → **Record payment**।
5. **Main Boss** (`dev.boss`): Company dashboard → বিক্রি, collection, profit বদলেছে → সংখ্যায় tap করে record দেখান।
6. **Safety:** Ops দিয়ে QR scan → inspection-এ critical Fail → hazard তৈরি → Holder assign → Ops resolve (ছবি) → `dev.safety.a` দিয়ে **Verify and close**।
7. **Offline:** Wi-Fi বন্ধ → inspection submit → "Not sent yet" → Wi-Fi চালু → নিজে থেকে পাঠায়।
8. **Chat আর call:** Seller ↔ Customer মেসেজ, meeting থেকে **Join video call**।

---

## ১২. যা এখনো পুরো কাজ করে না (সৎভাবে বলবেন)

- অ্যাপ বন্ধ থাকলে phone notification আসে না: এর জন্য Firebase setup লাগবে। অ্যাপ খোলা থাকলে Inbox-এ সব আসে।
- Mobile data দিয়ে call করতে production LiveKit সার্ভার লাগবে; একই Wi-Fi-তে call কাজ করে।
- Purchasing (bill, receive, issue, supplier payment), return আর credit note: automated test pass করেছে, কিন্তু ফোনে পুরোপুরি পরীক্ষা করা হয়নি।
- দুইটা আসল ফোনের মধ্যে call পরীক্ষা হয়নি (ফোন থেকে emulator-এ video call কাজ করেছে)।
- নেট না থাকলে প্রথম equipment খুঁজতে প্রায় ২০ সেকেন্ড লাগে।
- "All Staff / All Sellers" এর মতো স্বয়ংক্রিয় group নেই; সদস্য এক এক করে যোগ করতে হয়।
- Live location, map-এ চলাচল, indoor navigation আর 3D map চেষ্টা করেছিলাম, কিন্তু আসল ফোনে ঠিকমতো কাজ না করায় final অ্যাপে রাখিনি।
