# Use of AI Tools – AI Declaration

**Name:** Arafat Haque Biswas  
**Student ID:** 24241325  
**Course:** CSE489 – Mobile App Development  
**Project:** SafeStitch Business  
**Submission:** Final Project

## 1. How I used AI

The project idea, research, feature selection and requirements came from my own ideas and understanding. I wanted to develop an application that could help with business management and garment factory safety.

I mainly used Claude AI through Claude Code to develop this project. Claude helped me write most of the source code, implement features, develop the backend, fix errors, perform testing and prepare documentation.

Sometimes I felt that my prompts were not good enough or that I could not properly explain what I wanted. In those situations, I used ChatGPT to understand the problem, improve my prompts and find alternative solutions. Then I gave those instructions to Claude.

I spent almost three weeks working on different features. Developing the application was not as simple as giving one prompt and getting a complete working application.

## 2. How AI helped me in different parts of the project

### Project planning and requirements

I explained my project idea, the problems I wanted to solve and the features I wanted to include. Claude helped me organize the requirements and divide the project into smaller development tasks. ChatGPT also helped me explore possible features and improve my instructions.

### Android application development

I used Claude to develop the Android application using Kotlin and Jetpack Compose. Claude helped me create different screens, navigation systems, forms, dashboards and user interfaces.

Sometimes the design or functionality was different from what I had imagined. I had to explain my requirements again and ask Claude to make changes.

### Backend and database development

Claude helped me develop the Django backend, database models, database migrations and connections between the mobile application and the server.

I explained what information needed to be stored and how different users should access it. Claude helped implement those requirements and fix database-related problems.

### Login system and role-based access

I wanted different users to have different permissions depending on their responsibilities.

Claude helped me implement authentication, user roles, access permissions and separate dashboards. I checked whether users could access the correct features and whether restricted features were properly hidden or blocked.

### API integration

I used Claude to create and connect the APIs between the Android application and the Django backend.

This was one of the difficult parts of my project. Sometimes the APIs did not respond properly, and sometimes the application could not communicate with the server as expected.

I asked Claude to investigate the problems several times. When I could not explain the problem properly, I used ChatGPT to understand possible causes and prepare better instructions for Claude.

### QR code and barcode scanning

Claude helped me implement QR code generation, equipment identification, barcode scanning and camera integration.

However, this feature did not work properly in the beginning. Sometimes the camera crashed, sometimes the scanner could not detect a barcode, and sometimes equipment identification did not work as expected.

I spent almost one full week trying to solve these problems. I gave Claude multiple prompts, explained the errors repeatedly and tested different versions of the application.

Some solutions worked on the emulator but did not work properly on my physical phone.

Claude eventually helped fix several problems related to camera permissions, barcode detection, equipment identification and offline scanning. The corrected scanning features were successfully tested on my physical Android phone.

### Camera and photo evidence

I wanted users to capture photos during equipment inspections and hazard reporting.

Claude helped me implement camera access, image capturing, photo storage and permission handling. During testing, I faced application crashes and camera permission problems.

After several attempts, Claude helped fix these issues, and the photo-capturing functionality was tested on my phone.

### Offline functionality

I wanted some features to work without an internet connection because a stable internet connection might not always be available inside a factory.

Claude helped me implement local data storage, saved inspection drafts and synchronization with the backend when the internet connection became available again.

However, implementing offline functionality was difficult. I repeatedly tested the application with the internet connection turned off and on. Some problems were solved, but there are still limitations that require further improvement.

### Live location, maps and 3D views

I originally wanted to implement live location tracking, real-time movement on a map, indoor navigation and interactive 3D map views.

I used Claude to try different approaches for these features. I also used ChatGPT to understand possible solutions and improve my instructions.

Sometimes I gave very detailed prompts, but the results still did not work as expected. Some attempts showed partial results, but I could not make the features work reliably.

Despite spending a significant amount of time, I could not complete these features. Therefore, live location tracking, indoor navigation and 3D map views are not included in my final submitted application.

### Business management features

Claude helped me implement different business management features based on my requirements, including customer management, orders, production, inventory, invoices, payments, expenses and business dashboards.

I explained how I wanted the business processes to work and what information should be available to different users.

Claude helped convert those requirements into application screens, backend logic and database operations.

### Safety inspection and hazard reporting

I used Claude to implement equipment registration, inspection checklists, hazard reporting, photo evidence and corrective action tracking.

I wanted users to identify equipment using QR codes, perform inspections and report safety problems. Claude helped implement these features and their related backend functionality.

### Messaging, meetings and notifications

Claude helped me implement messaging, meeting scheduling, in-app notifications and voice and video calling functionality.

Some of these features required repeated changes because they did not initially work as expected. Certain features also require external services and additional testing, particularly push notifications and communication over production networks.

### Excel import and export

I used Claude to implement Excel file uploading, reading spreadsheet data, displaying information, generating charts and exporting business records.

During testing, some problems were identified in how data was processed and how duplicate entries were handled. Claude helped investigate and correct those problems.

### Application testing and debugging

Claude helped me run automated tests, identify errors, examine application logs and fix problems.

I also checked the application on the Android emulator and my physical Android phone. Claude assisted with physical device testing through a USB connection.

When a problem was identified, I explained what happened and asked Claude to investigate it. Sometimes fixing one problem created or revealed another problem, which required additional testing.

### Documentation and GitHub

Claude helped me prepare the README, technical documentation, test reports and project documentation.

It also assisted with Git commands, committing project files and uploading the final project to my GitHub repository under my direction.

## 3. Problems with AI prompts

One of the problems I faced was that AI did not always understand my requirements correctly.

For many features, I had to follow a process similar to this:

1. I gave Claude an initial prompt explaining the feature.
2. Claude generated or modified the code.
3. I tested the application and found that the feature did not work properly.
4. I explained the problem again with more details.
5. Claude tried another solution.
6. I tested the updated application again.
7. If the problem remained, I used ChatGPT to understand the issue or prepare a better prompt.

For some features, I needed four to five prompts or even more. Sometimes I provided very detailed instructions, but the feature still did not work.

There were also situations where I reached the AI usage limit before the problem was solved.

## 4. Emulator and physical phone problems

Another major difficulty was the difference between emulator testing and physical phone testing.

Sometimes a feature worked properly on the Android emulator, but when I installed the application on my physical Android phone, it did not work in the same way.

I had to repeatedly build the APK, install it, check the problem and give Claude further instructions.

Camera access, QR code scanning, barcode scanning, API connectivity and offline functionality were some of the areas where I faced difficulties.

## 5. Laptop and storage problems

I developed this project using my MacBook. During development, I faced several problems related to laptop performance and storage.

Sometimes, while running the Android emulator, building the application and using development tools, my MacBook became extremely slow or completely unresponsive. On some occasions, it froze or crashed.

I also faced storage problems because the Android SDK, Gradle caches, emulator files and multiple application builds occupied a large amount of space.

These problems interrupted my work several times and made the development process more difficult.

## 6. Features I could not complete

Although I spent almost three weeks working on the project, I could not implement every feature that I originally wanted.

Some of these features were:

- Real-time live location tracking.
- Live movement on maps.
- Indoor navigation.
- Interactive 3D map views.
- More advanced offline functionality.
- Additional real-time communication features.
- Fully configured production push notifications.

I tried several approaches using Claude and sometimes ChatGPT, but I could not complete all these features reliably.

I decided to focus on the main functionality rather than include incomplete features in the final submission.

## 7. What I learned

Before working on this project, I did not fully understand how difficult it could be to connect different parts of a mobile application.

Through this project, I learned more about:

- Android application development.
- Kotlin and Jetpack Compose.
- Django backend development.
- API integration.
- Database management.
- User authentication and permissions.
- QR code and barcode scanning.
- Camera integration.
- Offline data storage and synchronization.
- Application testing and debugging.
- Git and GitHub.
- Writing better instructions for AI coding tools.

I also learned that AI-generated code does not always work correctly. Using AI still requires checking the results, testing the application, understanding problems and repeatedly improving the instructions.

## 8. Final AI declaration

I acknowledge that I used Claude AI extensively throughout this project for source code generation, feature implementation, debugging, testing and documentation.

I also used ChatGPT for technical guidance, problem-solving, understanding errors and improving my prompts.

My involvement included developing the project idea, researching requirements, selecting features, providing instructions, reviewing results, identifying problems and checking the application's functionality.

The entire project was not completed using a single prompt. It required repeated instructions, testing, corrections and several unsuccessful attempts.

Despite my efforts, some of the features I originally planned could not be completed.

The final application itself does not contain any AI or language-model functionality.

I take responsibility for my submitted project, its current functionality and its limitations. Further testing and improvements are necessary before using the application in a real business environment.

## 9. Real examples from my prompts

These are copied exactly from my Claude Code records, with my spelling mistakes. The full text of all 101
records is in [Doc/AI_Prompts_Complete.md](Doc/AI_Prompts_Complete.md).

**QR scanning (almost a full week):**

- P014 (30 Nov): "run my full project i see some of not working  in my ph. like qr not working …". Claude
  added the user roles I asked for, but the scanner still did not work for me.
- P018 (30 Nov): "what happend why my qr code scenear not work mobile ?or laptop". Claude explained that the
  emulator's camera is fake, so a QR code I hold up never reaches the app.
- P109 (11 Dec): a detailed prompt asking Claude to test everything on my real phone. This found that barcodes
  were not read at all, a website QR code got the wrong message, and the app crashed when the camera permission
  was refused. These were fixed, and QR codes and barcodes now work on my phone.

**Live location (did not work in the end):**

- P043 (1 Dec): "i can't find live movemenet neat the fir exit"
- P045 (1 Dec): "but not show near the exit point not show the derection like google show near dectination if
  miss any road then automatic show what is the next way". Claude added directions and rerouting, and it worked
  on the emulator.
- P072 (5 Dec): "… i see the live location arrow fix point move 360 degree but not go forword and back word".
  On my real phone the dot still did not move properly indoors, so I left this feature out.

**My own mistakes:** in P085 I reported "wrong password", but I had typed the label `demo.admin.password=` as
part of the password. In P102 I got "permission denied" because I ran a script in my old project folder.

## 10. What works, what partly works and what I could not finish

| Status | Features |
|---|---|
| Works and tested on my phone (11 Dec 2026) | Sign-in and access for all 5 roles; buyers and meetings; orders, production and dispatch; invoices, payments, cashbook and dashboards; Excel upload, posting and charts; messages and in-app notifications; QR and barcode scanning; inspections with photos (also offline); hazards from report to verification |
| Partly working or only partly tested | Purchasing and stock (automated tests only); returns and credit notes (not tested on my phone); video calls (phone to emulator worked, two real phones not tested); phone push notifications (need a Firebase project); signed release build (upload key not created yet) |
| Tried, not finished, not in the final app | Live location tracking, real-time movement on a map, indoor navigation, 3D map views |

Details: [Doc/Known_Limitations.md](Doc/Known_Limitations.md) and [Doc/DEVICE-TEST-REPORT.md](Doc/DEVICE-TEST-REPORT.md).

## 11. Where to find everything

- My AI declaration in my instructor's format: [Doc/AI_Declaration.txt](Doc/AI_Declaration.txt) (same as
  [docs/AI_Declaration.txt](docs/AI_Declaration.txt))
- Every prompt with its source, and all the project documents: [Doc/README.md](Doc/README.md)
