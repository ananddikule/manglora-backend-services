# Manglora event planner

## Local development

Run Ollama on the Spring Boot host. This build uses `qwen3:4b` by default. If the model is missing, run `ollama pull qwen3:4b`. Check `ollama list` before starting Spring Boot. The phone connects to Manglora. It never needs direct access to Ollama.

From this directory, run `./gradlew bootRun` with the application database available. Liquibase applies 062-event-planner.sql and 063-planner-questions.sql using the existing master changelog. The changesets add two tables and seed 13 named occasions including Corporate event, one reusable custom questionnaire and 18 service questionnaires. Do not edit the seeds after application. Use the admin editor or a new changeset.

| Environment variable | Default | Use |
|---|---|---|
| OLLAMA_BASE_URL | http://127.0.0.1:11434 | Trusted model host, without /api/chat |
| OLLAMA_MODEL | qwen3:4b | Installed Ollama model tag |
| PLANNER_AI_ENABLED | true | Set false for manual questionnaires and price comparisons only |

Customer descriptions and preferences are sent to the configured model host. Keep it private. Avoid entering personal or contact information. Saving a plan or adding it to the cart stores the description, answers, event details and the selected estimate under that customer's account. Saving and cart membership are independent. Removing the last membership deletes that stored plan.

## Operation

Admin and Super Admin can view and create questionnaires. Only Super Admin can update or delete existing forms. Edits require the current version. Keep pricing question keys, types and choices stable. New questions capture preferences. New rules affecting price or eligibility need corresponding server logic and tests.

Customers open the floating AI button, choose an occasion or one service and confirm an event pin. The app checks the same public city catalogue as Explore before asking for the date. An empty city offers another map selection. A failed lookup offers a retry. After the date, guest count and budget, the app narrows service choices to the occasion and local inventory. Categories that depend on further answers stay visible until those answers can be checked.

The app sends each new chat step to Spring Boot. The server gives Ollama a question goal and approved topic context, without the map pin, address or customer replies. A typing bubble stays visible during requests. The server validates the wording and keeps the configured answer options, units and multi-select instructions. Consecutive questions on the same service can use the configured wording directly. When inference is busy, invalid or slower than 3.5 seconds, the app continues with its built-in prompt. The separate free-text interpretation feature sends the description to the model for editable suggestions.

The planner checks the public city catalogue, service-specific pricing rules and known availability conflicts. Ollama builds combinations by selecting references from the city catalogue. Spring Boot owns the item IDs, prices, eligibility checks and totals. The planner can still compare estimates when inference fails. Plans are for a single event date, with multiple meals and accommodation nights where specified. They do not place bookings, guarantee availability or include unlisted charges.

When no complete combination can be priced, the response includes a summary and an `issues` list with `code`, `service`, `part`, `editKey` and `message` where applicable. The chat offers targeted corrections to the existing draft. Required items are never silently dropped to make an estimate fit.

## Comparing plans

Tap **Compare plans** to see up to five complete package cards. Swipe or use the arrows to see each package's providers, services, prices, total and difference from the original budget. Phones show one card at a time and tablets show two side by side. When more results exist, a **Load more options** card follows the last package. Tapping it appends up to five packages. The first new package takes its place unless the customer has scrolled back to an earlier package.

When a complete package fits the budget, the planner shows affordable options. If every complete match costs more, the planner shows the lowest totals first. It keeps the original budget and all requested services. For a ₹1,00,000 budget, a ₹1,86,000 estimate shows **+₹86,000 over budget**, a ₹95,000 estimate shows **−₹5,000 under budget**, and an exact match shows **On budget**. The same comparison appears in details, saved plans and the cart. Customers can save a match or add it to the cart at its quoted price without changing the budget.

Tap a package or **View package details** in comparisons, **My plans** or the cart. The breakdown groups the quoted items by service and provider ID. On phones the shortcuts jump to each provider. On tablets the summary and price list remain beside the details. Tap the provider name to see the current listing and prices.

Each priced line can carry an ordered `details` object containing public facts about the selected offer and its linked components. The server builds these from the same masked catalogue data used to calculate the quote. The client displays these facts separately from the customer's requests. New saved plans retain their original details. Older estimates still show the quoted items, quantities and prices. Saving a newly calculated matching option or adding an older saved plan to the cart refreshes missing details after server validation. The existing plan table stores the JSON, so this change requires no schema migration.

Android sends the event and `"pageSize": 5` to `POST /api/planner/generate`. When `hasMore` is true, repeat the same request with `cursor` set to the last `nextCursor`. Keep the original event separate for saves. Changing the event starts a new comparison without a cursor. Older clients can still request a single list with `planCount` from 1 through 50, defaulting to 10 when pagination is omitted.

1. Spring Boot reads all public providers in the selected city for the requested services in batches. It calculates current costs, quantities, provider availability and individual requirements including separate meals and hosted functions. If a required service has no eligible offer, the server returns the specific issue. If the lowest complete estimate exceeds the budget, the server returns the closest combinations directly from the price queue with `aiUsed=false`, skipping inference. Otherwise it proceeds with the usual in-budget comparison.
2. The model sees anonymous provider references, public service and package information, rates, reviews and distances when known. Unavailable or unpriced items remain in the catalogue for context. Repeated terms use shared columns, and broad searches condense descriptions while retaining rates. Large catalogues are reviewed in pages. The final composition prompt highlights the providers suggested on those pages. If the billable choice table itself is too large, the planner keeps the least costly selection for each requirement and gives the model's page picks priority for the remaining space.
3. Ollama returns ordered arrays of choice numbers, one per requirement. Spring Boot rejects unknown references, extra or missing entries, duplicate combinations and totals above budget. When a multi-service response repeats choices, one follow-up can ask the model to complete alternatives around different affordable providers within the same time limit. It uses decimal rupees and permits an exact budget match. No database credentials, SQL tools or MCP server are required by Ollama.
4. Each page contains distinct, complete combinations. `aiCount` gives the number of leading options on that page that came from Ollama, with `aiUsed` retained for older app versions. When inference is disabled, times out or produces too few valid choices, the server fills remaining places using the lowest estimate, requested priority, nearby providers and other affordable alternatives. **Saving money** preserves cheapest-first ordering throughout. The response may contain fewer plans when fewer combinations exist.
5. Android renders the visible packages and their immediate neighbours. Each package has its own save and cart actions. Saving or adding a choice to the cart rechecks all its items and prices against a fresh database read without repeating inference. The cursor stays out of saved events and the cart.

Each click rereads the current public prices and availability. The stateless cursor stores only positions of prior choices and a digest of the event and catalogue. A changed event or inventory returns HTTP 409 so the app can keep existing cards visible and ask the customer to recalculate. The cursor is limited to 32 KiB before Base64 encoding. One lookahead detects the final page even when it has exactly five items. The server can reuse anonymous vendor recommendations for identical model review inputs for five minutes. It never caches prices or completed plans for paging.

Each generation request allows up to 210 seconds for catalogue review and combination proposals together. Only the Android generation call gets a 225-second read timeout. Larger local catalogues can take several minutes.

The configured model host receives the customer's answers, description and occasion, including a typed custom event. The structured map address, pin, contact fields and internal identifiers stay on the backend. Avoid personal data in free text.

## Event-specific planning

Customers can type any event directly or use Other. Corporate event is a shortcut on the first screen. Its configured subtypes, such as Conference and Product launch, also work as typed choices. A customer who wants a distinct title containing a preset word can use Other. A description can contain up to 1,000 characters. When it does not identify a usable title, the chat asks for a short name of up to 100 characters and retains the suggested details.

For unlisted occasions, Android uses the custom form and lets the customer pick services or describe them. The typed `eventName` stays separate from the editable plan `name`. Older requests without that field use their plan name. An exact custom anchor rate takes precedence over the generic Other Events rate if an eligible provider has one. The original vendor item and listed price are used when saving the quote and adding it to the cart.

The customer questionnaire response includes a scope for each occasion. Its services are the available choices, with the preset's own services preselected for named occasions. The app filters service prompts and answer choices using the scope. The server applies the same constraints to model suggestions and quote requests. Admin questionnaires retain all of their original options.

The anchor questionnaire supports multiple events. If an occasion determines one rate, such as Birthday Party, Android supplies that answer automatically. For a wedding or a standalone search, the customer can select several applicable functions. Each selected function needs a quoted item. The requested duration applies separately to every function on the plan date. Providers may differ.

Liquibase applies the anchor upgrade in 064 to existing as well as new installations. The optional omerga-demo change in 065 appends birthday décor and vegetarian party meals to two untouched sample profiles. Restart the service with its normal database configuration before testing the updated app.

## Guided questions and pricing

For an individual service, one headcount covers the people travelling, staying, eating dessert or getting ready. For a whole event, the customer can choose everyone or a smaller group. A blank travel distance limits suggestions to priced travel packages. With no cake weight, offers show the bakery’s sizes and listed servings where available. If the print count is unknown, the estimate uses the shop’s minimum, or one unit if no minimum is listed. Customers still choose meals, food preferences and any paid flower extras themselves.

Florist packages use the studio’s listed contents and quantities. A ready-made floral decoration set can also serve as the base. Only the explicit `florists.extras` answer `Add extra flower sets` adds a paid extra. A package gets a separate set at its minimum sale quantity, possibly from another florist in the same city. When only sets are available, one more set is priced with the base order using the shop’s stock and bulk tiers. Old flower counts do not authorize extras.

Restart the backend to apply Liquibase files 066–068. These update the florist questionnaire, add optional Omerga demo sets and simplify the standard questionnaire prompts. Existing custom wording on other forms is preserved.

### Printing products

Liquibase file 069 enables multiple selections for `printing_services.product` on existing and new installations. Each product must have its own priced line in every package. Different shops in the selected city can supply different items. A single product retains `printing_services.quantity`. For multiple products, send the exact option label after `printing_services.quantity.` for each count, such as `printing_services.quantity.Invitation Cards`. Omit an optional count to use that shop’s minimum for that item. A shared count or a count for a product that was not selected is rejected.

### Multiple selections

Liquibase file 070 upgrades compatible service and event questions to multiple choice. Each answer remains a list of the original option values. The Android planner expands older combined photo delivery and venue answers into two editable chips. No preference is exclusive.

Choosing indoor and outdoor together requires one package that includes both settings. Choosing several diets requires each selected meal to cover every requested diet. The planner prices one plate per guest for each meal. It does not assume a split between diets. Other choices such as tent areas, photo delivery and makeup styles guide recommendations and remain part of the saved request. Confirm those preferences with the provider.

### Omerga snack menus

Liquibase migration 071 adds snack plates for 50–1,000 guests to the original ten Omerga demo kitchens. Each has a vegetarian plate, two have Jain options and three offer a separate mixed menu. For a sample quote, choose Catering, Vegetarian and Snacks for 100 guests in Omerga. Samosa and tea cost ₹60 per plate, or ₹6,000 in total.

Restart the updated API to apply this migration. It also runs in the `schema` context when the Omerga caterers were previously imported. It skips edited profiles and leaves new databases without demo providers unchanged until the optional `omerga-demo` import.

## Event location

`POST /api/planner/generate` accepts an optional `eventPin` alongside `city` and `state`. The app supplies the city and state for the confirmed point. The server filters by those names and does no further geocoding. Older city-only requests and plans remain valid. A pin needs latitude from −90 to 90, longitude from −180 to 180 and a nonblank address of up to 1,000 characters.

```json
{
  "city": "Omerga",
  "state": "Maharashtra",
  "eventPin": { "latitude": 17.84, "longitude": 76.62, "address": "West entrance, Omerga" }
}
```

Each eligible item with a public location gets an approximate straight-line `distanceMetres` from the event pin. A missing distance means the pin or public location was unavailable. The planner uses distance to break price ties and can include a distinct nearby alternative alongside the lowest estimate and a priority option. It chooses a nearby affordable provider for each requested service in order, reserving the minimum price of all remaining services. Transport fares still use the requested trip distance.

When saving, send the same request and one returned option with its distances. The server recalculates the option and stores the event pin with the owner's plan and cart group. The model receives neither the map pin nor provider coordinates. Avoid entering addresses in free text, which is shared with the model.

## API and tests

All paths below are relative to the existing backend context. All calls require the authenticated role.

| Route | Purpose |
|---|---|
| GET /api/planner/questionnaires | Active forms for customers, all forms for admins |
| POST /api/planner/questionnaires | Create a form |
| PUT or DELETE /api/planner/questionnaires/{id} | Super Admin updates or removes a form. DELETE takes version as a query parameter |
| GET /api/planner/coverage | Public service keys for city and optional state |
| GET /api/planner/inventory | Filter by questionnaireId, city, optional state, date and guests before showing service chips |
| POST /api/planner/inventory | Check a custom event using eventName, city, optional state, date and guests in the request body |
| POST /api/planner/chat | Ask for the next prompt using questionnaireId, step, previous, services, guests and budget. Empty prompt selects the Android fallback |
| POST /api/planner/interpret | Suggest editable answers from a description |
| POST /api/planner/generate | Request five plans with pageSize=5, then send cursor to fetch more |
| GET or POST /api/planner/plans | List plans or store one validated option |
| PUT /api/planner/plans/{id} | Set saved and inCart flags |
| GET /api/cart | Send X-Cart-Events with value true to include event groups. Add summary=true for the badge count |

Run `./gradlew test` for the isolated H2 suite. Run `RUN_PLANNER_OLLAMA=true ./gradlew test --tests '*Planner*OllamaTests' --rerun-tasks` for optional live model checks with synthetic data. The model checks use a local default endpoint and do not depend on the configured PostgreSQL database.
