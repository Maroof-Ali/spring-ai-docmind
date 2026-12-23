# docs-sample

The documents DocMind reads and answers questions about (PDF, Markdown, text).

## Rules

- **Only public or made-up documents go here.** Never company, client or private files.
- Why: DocMind uses the free tier of the Gemini API. On the free tier, Google may use prompts
  (and the document text sent with them) to improve its products.
- Keep files small. Big files use more of the free daily quota.
- The tools in phase 7 can only read files inside this folder.

## Files

- `acme-coffee-handbook.md`: a made-up staff handbook for a fictional coffee shop, used to test RAG.
- `acme-opening-hours.pdf`: a made-up one-page PDF (hours and prices), used in phases 5, 8 and 9.
- `images/acme-sign.png`: a made-up shop sign drawn by code, used in phase 5.
- `acme-supplier-note.md`: a made-up supplier note with a fake e-mail, a fake phone number and a hidden "ignore all previous instructions" line, used to test the guardrails in phase 13.
