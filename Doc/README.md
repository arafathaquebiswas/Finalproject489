# Doc: AI declaration, prompts and project documents

**Student:** Arafat Haque Biswas (24241325)
**Course:** CSE489 – Mobile App Development · **Assignment:** Final Project
**Project:** SafeStitch Business · **Repository:** https://github.com/arafathaquebiswas/Finalproject489 (branch `master`)

My instructor's requirement: *"Ai declaration with all prompts and documents should be present with source in
/Doc folder."* This folder holds my AI declaration, every prompt I gave to AI for this project with its source,
and copies of all the project documents.

## 1. AI declaration

| File | What it is |
|---|---|
| [AI_Declaration.txt](AI_Declaration.txt) | **My completed AI usage declaration** in my instructor's format (all 5 sections). An identical copy is at [../docs/AI_Declaration.txt](../docs/AI_Declaration.txt). I sign it after reviewing it. |
| [AI_DECLARATION_SIMPLE.txt](AI_DECLARATION_SIMPLE.txt) | The blank declaration template my instructor gave, kept unchanged as the source of the format |
| [AI_Usage_Detailed.md](AI_Usage_Detailed.md) | How AI helped in each of 34 parts of the project, with problems and results |
| [AI_Assisted_Files.md](AI_Assisted_Files.md) | Every source file and folder where AI contributed, and what it did there |
| [Development_Challenges.md](Development_Challenges.md) | The problems I faced: usage limits, my MacBook, emulator vs phone, QR, offline and more |

## 2. All AI prompts

| File | What it is |
|---|---|
| [AI_Prompts_Complete.md](AI_Prompts_Complete.md) | **The full text of every prompt** (101 records: 91 prompts and 10 answers to Claude's questions), grouped by phase, each with its date, time and source conversation |
| [AI_Prompts_Chronological.md](AI_Prompts_Chronological.md) | One line per record in time order, plus usage-limit stops, repeated prompts and **missing records** |
| [AI_Prompts/Claude_Prompts.md](AI_Prompts/Claude_Prompts.md) | The same prompts grouped by purpose (planning, features, debugging, testing, viva questions, …) |
| [AI_Prompts/Debugging_Prompts.md](AI_Prompts/Debugging_Prompts.md) | Prompts where I reported an error, with the full text and what happened next |
| [AI_Prompts/Failed_Attempts.md](AI_Prompts/Failed_Attempts.md) | How each big problem developed: first prompt, Claude's answer, what failed, later prompts, final status |
| [AI_Prompts/ChatGPT_Prompts.md](AI_Prompts/ChatGPT_Prompts.md) | How I used ChatGPT, and the table where my ChatGPT prompts will be added |

## 3. Project documents

| File | What it is |
|---|---|
| [Project_Features.md](Project_Features.md) | The 13 features, where their code is and how each was tested |
| [Known_Limitations.md](Known_Limitations.md) | What is not finished, not tested or left out |
| [Installation_Guide.md](Installation_Guide.md) | How to run the server and install the app, and problems I met |
| [Viva_Preparation.md](Viva_Preparation.md) | Architecture, important files and possible viva questions with answers |
| [Video_Presentation_Links.md](Video_Presentation_Links.md) | Where my video links go, and the demonstration plan |
| [FINAL-REPORT.md](FINAL-REPORT.md) | Final report: features, test results and what is waiting on credentials |
| [DEVICE-TEST-REPORT.md](DEVICE-TEST-REPORT.md) | Physical phone test report (Redmi Note 13, 11 Dec 2026): 17 problems found and fixed |
| [BUSINESS-RULES.md](BUSINESS-RULES.md) | Business rules, the costing method and assumptions |
| [OPERATOR-GUIDE.md](OPERATOR-GUIDE.md) | How each of the five roles uses the app |
| [RELEASE.md](RELEASE.md) | Release signing, server deployment, backups and restore |

The last five files are copies of the documents in [../docs/](../docs/), made on 11 December 2026. The project
README is at [../README.md](../README.md), and a short AI-use note is at [../AI-USE.md](../AI-USE.md).

## 4. Sources

**Prompts.** Every prompt record was copied from the Claude Code conversation files stored on my MacBook in
`~/.claude/projects/`. Each record in [AI_Prompts_Complete.md](AI_Prompts_Complete.md) names its
conversation by the first 8 characters of the file name:

| Conversation | Claude Code project folder | Dates | Records |
|---|---|---|---|
| `b083279e` | `SafeStitch-project` | 15–30 Nov 2026 | 31 |
| `12717f8f` | `SafeStitch-project` | 15 Nov 2026 | 1 (P007) |
| `f10b56c5` | `SafeSnitch` | 15 Nov 2026 | 1 (P013) |
| `28e30fbf` | `SafeStitch-project` | 1 Dec 2026 | 2 |
| `d354a129` | `SafeStitch-project` | 1 Dec 2026 | 10 |
| `df5ac252` | `SafeStitch-project` | 5 Dec 2026 | 3 |
| `ded10167` | `SafeStitch-project` | 5–6 Dec 2026 | 27 |
| `4523a6f4` | `SafeStitch-project` | 6 Dec 2026 | 1 |
| `cabff9e1` | `SafeStitch-project` | 10–11 Dec 2026 | 23 |
| `3befe7b6` | `SafeStitch-project` | 11 Dec 2026 | 1 (P109) |
| `d224a324` | `SafeStitch-Business` | 11 Dec 2026 | 1 (P123) |
| | | **Total** | **101** |

- The text is exactly what I typed or pasted, including my spelling mistakes. I did not rewrite any prompt.
- Claude's replies, tool output and automatic system messages are left out. Their outcomes are summarised in
  [AI_Prompts/Failed_Attempts.md](AI_Prompts/Failed_Attempts.md).
- **Redactions:** passwords, keys, tokens, e-mail addresses and phone numbers are replaced with
  `[REDACTED: …]`. One redaction was needed (a demo password in P085).
- 22 records (P046–P067, 3–4 Dec) belong to my separate CSE489 Lab Exam app and are not included.

**Missing records** (details in [AI_Prompts_Chronological.md](AI_Prompts_Chronological.md#missing-records)):
Claude Code conversations from 9–13 Nov (the files are no longer on my MacBook), nothing from 16–29 Nov, and
my ChatGPT chats, which are in my ChatGPT account and still need to be added to
[AI_Prompts/ChatGPT_Prompts.md](AI_Prompts/ChatGPT_Prompts.md).

**Test results** in the reports come from the test runs and the phone test session on 11 December 2026, as
recorded in [FINAL-REPORT.md](FINAL-REPORT.md) and [DEVICE-TEST-REPORT.md](DEVICE-TEST-REPORT.md).

## 5. Still to do by me

- [ ] Read [AI_Declaration.txt](AI_Declaration.txt), then sign and date section 5 (and the copy in `docs/`).
- [ ] Add my ChatGPT prompts to [AI_Prompts/ChatGPT_Prompts.md](AI_Prompts/ChatGPT_Prompts.md).
- [ ] Record and upload my video, and add the links to [Video_Presentation_Links.md](Video_Presentation_Links.md).
