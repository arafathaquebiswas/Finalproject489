# Video presentation links

Arafat Haque Biswas (24241325) · CSE489 Final Project · SafeStitch Business

**No video has been uploaded yet.** I will add the real links below after recording and uploading. Before
submitting, I will check that each link opens without signing in (for example, an "Unlisted" YouTube video
or a Google Drive file shared with "Anyone with the link").

| No. | Video | Link | Length | Uploaded on |
|---|---|---|---|---|
| 1 | Full project demonstration | *(add link)* | | |
| 2 | *(optional)* Code walkthrough | *(add link)* | | |

## Plan for the demonstration

Show only what works and was tested on my phone ([DEVICE-TEST-REPORT.md](DEVICE-TEST-REPORT.md)). For each
part, say which role I am signed in as.

1. **Introduction (about 1 minute):** my name, student ID, the project's purpose, and that it is one Android
   app (Kotlin, Jetpack Compose) and one Django server.
2. **Roles:** the demo-account list on the sign-in page. Sign in as the Main Boss and show the home tiles, then
   sign in as a Seller and a Customer to show that each sees different tiles.
3. **Orders to cash:** the customer places an order, the seller confirms it, operations staff record
   production and dispatch, the holder invoices it and records a payment, and the dashboard shows the figures.
4. **CRM and meetings:** create a buyer, book a meeting, show the clash check, and answer *I'll attend*.
5. **Messages:** as the seller, send a message to a buyer.
6. **Equipment inspection:** scan an equipment QR label with the real camera, fill in the checklist with a
   failed item and a photo, and show that the failed critical item opened a hazard.
7. **Offline:** turn Wi-Fi off, finish an inspection (*Not sent yet*), turn Wi-Fi on and show that it is sent.
8. **Hazard workflow:** report → assign → resolve with a photo → verify by a different person.
9. **Excel:** upload a sheet, match the columns, post the rows and show the chart.
10. **Limitations (be honest):** phone push needs Firebase, calls over mobile data need a production LiveKit
    server, purchasing was tested only by automated tests, and live location and indoor navigation are not in
    the final app.
11. **AI use:** I used Claude for most of the code and ChatGPT to improve my prompts and understand errors; the full declaration and
    every prompt are in the `Doc/` folder.

## Before recording

- Start the server with `HOST=0.0.0.0 scripts/dev.sh` and check the phone's *Server settings*
  ([Installation_Guide.md](Installation_Guide.md) §4).
- Do not show the file `backend/.dev/seed-credentials.txt` or any password on screen.
- Have a printed or on-screen QR label ready (*Print label* in an equipment page can save it as a PDF).
