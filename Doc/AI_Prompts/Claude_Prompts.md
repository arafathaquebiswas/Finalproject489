# Prompts to Claude, grouped by purpose

All of these prompts were sent to **Claude** through **Claude Code** (Anthropic's coding assistant), which read and changed the project files, ran the builds and tests, and drove the emulator and my phone. The full text of every prompt is in [../AI_Prompts_Complete.md](../AI_Prompts_Complete.md).

101 records: 91 prompts and 10 answers to Claude's questions.

| Purpose | Records |
|---|---|
| Planning, requirements and design | 13 |
| Feature implementation | 10 |
| Debugging and fixing errors | 10 |
| Running, installing and testing | 8 |
| Removing a feature | 1 |
| Questions to understand my own app (viva preparation) | 39 |
| Documentation and diagrams | 6 |
| Git, GitHub and submission | 9 |
| Short follow-ups (asking Claude to continue or finish) | 5 |

## Planning, requirements and design

| No. | Date | Start of the text |
|---|---|---|
| P001 | 15 Nov 04:48 | # MASTER PROMPT — COMPLETE PROJECT ANALYSIS AND MOBILE APP WIREFLOW GENERATION ## YOUR ROLE Act as a Senior Software Architect, Android Developer, UI/UX Designer, Software Testing … |
| P002 | 15 Nov 09:30 | # SAFESTITCH — COMPLETE WIREFLOW CORRECTION, MISSING ARROWS, AND INFORMATION AUDIT ## IMPORTANT: CONTINUE THE EXISTING WORK You previously analyzed my SafeStitch Android project an… |
| P003 | 15 Nov 10:22 | # SAFESTITCH — FINAL PROFESSIONAL WIREFLOW DESIGN AND ACCURACY IMPROVEMENT You have already completed the SafeStitch application wireflow and generated 11 diagrams. I have reviewed… |
| P004 | 15 Nov 10:55 | # SAFESTITCH — FINAL FILE CLEANUP FOR UNIVERSITY SUBMISSION I have reviewed my `docs/project-diagrams/` folder. There are too many diagrams, duplicate exports, archives, reports, g… |
| P005 | 15 Nov 11:01 | # SAFESTITCH — COMPLETE WIREFLOW CORRECTION, MISSING ARROWS, AND INFORMATION AUDIT ## IMPORTANT: CONTINUE THE EXISTING WORK You previously analyzed my SafeStitch Android project an… |
| P006 | 15 Nov 11:02 | Your questions have been answered: "This audit brief was already completed, and a re-check against the current code still finds 0 missing arrows (188/188 navigation actions drawn, … |
| P010 | 15 Nov 19:06 | read carefully my Wireflow and creat my ER diagram drow.io formate |
| P011 | 15 Nov 19:19 | Can you please extend my database structure and then design my ER diagram |
| P012 | 15 Nov 19:20 | Your questions have been answered: "Should extending the SafeStitch database change the real Android app, or only the ER diagram design? (Earlier you asked me not to alter the app'… |
| P017 | 30 Nov 21:55 | i see all work not properly also not mentent all these I need a straightforward Android app that lets field staff collect asset-related inspection data, attach photos on the spot, … |
| P036 | 01 Dec 18:03 | I want three type of users in total, Normal user that needs no login, Administrator of the institution who will upload the blue print and will keep everything under observation. an… |
| P100 | 10 Dec 23:27 | / # / Feature / What it delivers / /---/---/---/ / 1 / **Multi-business management and role-based access** / The Main Boss oversees the company. Each Business Holder manages assign… |
| P115 | 11 Dec 15:28 | Where is the option? I can't find the option to view or manage all user roles. Also, how can I connect with a specific person, make group calls, and create groups such as All Staff… |

## Feature implementation

| No. | Date | Start of the text |
|---|---|---|
| P014 | 30 Nov 20:51 | run my full project i see some of not working in my ph. like qr not working also use not define like admin , garmence employeer,security user base not currently .if i use mobile ph… |
| P015 | 30 Nov 20:59 | Your questions have been answered: "SafeStitch has only Admin and Inspector users today. What should the new 'garment employee/employer' user be able to do?"="Factory worker (emplo… |
| P026 | 30 Nov 22:58 | build hazard reporting |
| P044 | 01 Dec 20:55 | admin provide this type of layout fire exit or emargency exit flor wise empoyee or members when open app live show where is currently he is near fire exit or emargenly road |
| P045 | 01 Dec 21:09 | but not show near the exit point not show the derection like google show near dectination if miss any road then automatic show what is the next way |
| P072 | 05 Dec 15:05 | but i can't find login log out how role base will loging the system . also i see the live location arrow fix point move 360 degree but not go forword and back word |
| P073 | 05 Dec 15:30 | Your questions have been answered: "Campus Navigator has no sign-in or sign-out screen by design. Normal users need no account. Staff (Institution Admin, Platform Admin) activate t… |
| P104 | 11 Dec 09:45 | do your self also add some demo id and pass |
| P109 | 11 Dec 10:20 | Implement role-based demo login functionality and thoroughly test the entire application directly on my connected physical Android phone. ### 1. Role-Based Demo Login - Display eve… |
| P118 | 11 Dec 15:39 | Buyers (CRM) and meetings ◐ Buyers tested on phone; meetings only by automated tests Notifications ◐ In-app inbox works on phone; phone push alerts not set up yet Excel ◐ Export wo… |

## Debugging and fixing errors

| No. | Date | Start of the text |
|---|---|---|
| P007 | 15 Nov 15:02 | fix the problem Execution failed for task ':app:validateSigningDebug'. > Keystore file '/Users/arafat/Desktop/SafeStitch-project/debug.keystore' not found for signing config 'debug… |
| P018 | 30 Nov 22:11 | what happend why my qr code scenear not work mobile ?or laptop |
| P019 | 30 Nov 22:21 | use the qr code and cheack work or not i think not work random qr not dected not give any answer also |
| P037 | 01 Dec 18:16 | read my full code and find where is not working |
| P043 | 01 Dec 20:46 | i can't find live movemenet neat the fir exit |
| P069 | 05 Dec 08:35 | Yes, I authorize you to fix Problems 1, 2, and 3, along with the hardcoded signing password issue. You are responsible for implementing the fixes, running tests, and verifying the … |
| P085 | 05 Dec 21:51 | [5/12/26, 9:50:39 PM] Arafat: demo.admin [5/12/26, 9:50:46 PM] Arafat: demo.admin.password= [REDACTED: password] wrong password |
| P102 | 11 Dec 09:41 | arafat@Windows SafeStitch-project % scripts/create-upload-key.sh zsh: permission denied: scripts/create-upload-key.sh arafat@Windows SafeStitch-project % |
| P103 | 11 Dec 09:44 | arafat@Windows SafeStitch-project % scripts/create-upload-key.sh zsh: permission denied: scripts/create-upload-key.sh arafat@Windows SafeStitch-project % >. ./gradlew :app:bundleRe… |
| P105 | 11 Dec 09:47 | arafat@Windows SafeStitch-project % cd ~/Desktop/SafeStitch-Business && scripts/dev.sh ==> Starting PostgreSQL on 127.0.0.1:55432 ==> Starting Redis on 127.0.0.1:56379 ==> Starting… |

## Running, installing and testing

| No. | Date | Start of the text |
|---|---|---|
| P042 | 01 Dec 20:42 | run emulator i want to cheak all work or not |
| P082 | 05 Dec 21:18 | install in my phn |
| P097 | 06 Dec 15:15 | run elulator in my macbook |
| P107 | 11 Dec 09:54 | installah in my mobile phnone |
| P108 | 11 Dec 10:02 | i give you full access my mobile phn and my macbook you can do then if yes then do that |
| P110 | 11 Dec 10:35 | Your questions have been answered: "Camera test: a big QR code is now on your Mac screen (Chrome, full screen). Please hold your phone or prop it up so its BACK camera faces the Ma… |
| P111 | 11 Dec 10:41 | Your questions have been answered: "The phone camera keeps reading a qrcode-monkey.com QR code instead of my test page. Please close or hide the qrcode-monkey page, then point the … |
| P112 | 11 Dec 11:18 | Your questions have been answered: "I'm testing on your phone right now. In the last 2 minutes, the camera permission dialog appeared twice and was answered 'Allow' by a tap on the… |

## Removing a feature

| No. | Date | Start of the text |
|---|---|---|
| P038 | 01 Dec 19:59 | I want to completely remove the Gemini AI integration from the SafeStitch app, not fix or replace it with another AI provider. ### 1. Completely remove AI features - Remove the Gem… |

## Questions to understand my own app (viva preparation)

| No. | Date | Start of the text |
|---|---|---|
| P008 | 15 Nov 15:24 | read all of the files and tell me about this project, what's it's purpose like a summary |
| P020 | 30 Nov 22:34 | but the passwrord not show this work properly or not how i understand |
| P021 | 30 Nov 22:36 | if sir ask me what is the app what is the facility tell me in vaiva how i tell him i have zero idea about the apps |
| P022 | 30 Nov 22:38 | fire alam ,light, fire exit ,fire wter what about this |
| P024 | 30 Nov 22:50 | what is work employee ,admin ,Admin,Security officer like suppose currently the 3 flor emargency door not wrok or everyone clam down lifet or other or 4th flor fire nothing don't k… |
| P025 | 30 Nov 22:55 | how to do mor advance the employee part so that work becouse sir can ask why need then the app whatapps grup can slove all of the problem |
| P027 | 30 Nov 23:38 | how to do mor advance the employee part so that work becouse sir can ask why need then the app whatapps grup can slove all of the problem |
| P028 | 30 Nov 23:39 | if sir ask me what is the app what is the facility tell me in vaiva how i tell him i have zero idea about the apps |
| P029 | 30 Nov 23:43 | if rendom qr code not can scearn how it will know that qr is random or this is our company or fir exit product hot do the qr know |
| P030 | 30 Nov 23:46 | this qr code how will generated |
| P031 | 30 Nov 23:54 | it means admin or other creat qr ? |
| P032 | 30 Nov 23:55 | what is the best part and worst part in my app |
| P033 | 30 Nov 23:57 | is possible solve Worst parts 👎 (weakest first)? |
| P034 | 01 Dec 09:41 | Read this entire file and tell me about the project in summary? |
| P039 | 01 Dec 20:39 | how maany feature has |
| P040 | 01 Dec 20:41 | what is the best part in the app |
| P041 | 01 Dec 20:41 | what is the worst pat |
| P068 | 05 Dec 08:23 | read my full code and tell me which which is work properly which which facility has in this project |
| P074 | 05 Dec 15:53 | how mane role has which role which work tell me |
| P081 | 05 Dec 21:17 | tomorow has vaiva this 50 % tell me what the faciliyu i can show my madam |
| P083 | 05 Dec 21:20 | campus navigator which which i will show tommorow |
| P084 | 05 Dec 21:43 | tell me id and pass |
| P086 | 05 Dec 22:11 | give me everyone id and password |
| P087 | 06 Dec 10:03 | tell me which which facility part i want to show them iwhere where is their code safestitch 50% where |
| P088 | 06 Dec 13:14 | where is photo store |
| P089 | 06 Dec 14:16 | amar database ki phn e naki kothai |
| P090 | 06 Dec 14:19 | how is my database collected with my mobile app |
| P091 | 06 Dec 14:26 | ami je pic tulrtechi kothai save hocche pic safestitch 50 er |
| P092 | 06 Dec 14:40 | where is loging system |
| P093 | 06 Dec 14:41 | where is the reopt file if |
| P094 | 06 Dec 14:46 | where is locationn creat file |
| P095 | 06 Dec 14:49 | where is show hazez alam |
| P096 | 06 Dec 15:11 | ami ektu age ja ja question korchi amake sob bangla te bujao photo store er file kothai ase location koi creat kortechi hezel alam |
| P098 | 06 Dec 15:18 | equitment part where in my code |
| P099 | 10 Dec 20:30 | tell me all feature in mu project |
| P106 | 11 Dec 09:52 | tell me my foldrer name |
| P114 | 11 Dec 15:24 | who can call ? |
| P116 | 11 Dec 15:37 | how many facility how many work ? |
| P117 | 11 Dec 15:39 | who creat qr ? |

## Documentation and diagrams

| No. | Date | Start of the text |
|---|---|---|
| P009 | 15 Nov 15:25 | Make a pdf |
| P035 | 01 Dec 09:45 | Create a .MD file about this projects context |
| P070 | 05 Dec 10:14 | Claude, thank you. I approve the next steps, with the following requirements. ### 1. Wireflow Diagram Please update the 01 wireflow diagram to match the latest application. - Prese… |
| P121 | 11 Dec 17:02 | Update my CSE489 final project AI declaration and documentation according to my instructor's mandatory submission requirements. **Name:** Arafat Haque Biswas **Student ID:** 242413… |
| P122 | 11 Dec 17:34 | Your questions have been answered: "Your records disagree about ChatGPT. On 5 Dec you answered Claude 'I did not use ChatGPT', but the 50% milestone's AI-USE.md says ChatGPT helped… |
| P123 | 11 Dec 17:54 | Ai declaration with all prompts and documents should be present with source in /Doc folder. |

## Git, GitHub and submission

| No. | Date | Start of the text |
|---|---|---|
| P013 | 15 Nov 22:39 | All submission of project milestones and lab exam be submitted to git with public permission or acccess given to me github handler: rahman9909 …or create a new repository on the co… |
| P075 | 05 Dec 17:17 | My current VS Code workspace contains the complete SafeStitch project. Original full project repository: https://github.com/arafathaquebiswas/SafeStitch-project I have already manu… |
| P076 | 05 Dec 19:40 | Before I approve the final GitHub push, complete the following tasks. 1. Fix the known bug where an unfinished inspection can be continued by a different user on the same phone. Ad… |
| P077 | 05 Dec 19:46 | Your questions have been answered: "For AI-USE.md: there is no record of ChatGPT in your project files or commit history, so I can only write what you tell me. Did you use ChatGPT … |
| P078 | 05 Dec 21:03 | Approved. Both milestone APKs are installed on my emulator, and the backend returns HTTP 200. I have completed emulator testing. Commit and push only to my existing SafeStitch-50-P… |
| P079 | 05 Dec 21:10 | I repeatedly instructed you not to add AI collaborators. Now GitHub displays Claude beside my username on the SafeStitch-50-Percent repository. Investigate the following: 1. Verify… |
| P080 | 05 Dec 21:14 | Choose Option B. 1. Disable Claude Code's automatic AI co-author attribution for future commits and pull requests. 2. Add a clarifying sentence to AI-USE.md explaining that AI assi… |
| P119 | 11 Dec 16:29 | Push my complete CSE489 final project from the current local project directory to my new GitHub repository. **Repository:** https://github.com/arafathaquebiswas/Finalproject489.git… |
| P120 | 11 Dec 16:32 | Your questions have been answered: "Which local folder is your CSE489 final project to push to Finalproject489 (master)? SafeStitch-Business is the business-management app (Django … |

## Short follow-ups (asking Claude to continue or finish)

| No. | Date | Start of the text |
|---|---|---|
| P016 | 30 Nov 21:52 | complited your work |
| P023 | 30 Nov 22:47 | need anything? |
| P071 | 05 Dec 14:36 | complited your work |
| P101 | 11 Dec 09:21 | do your work again |
| P113 | 11 Dec 14:55 | complited your work |