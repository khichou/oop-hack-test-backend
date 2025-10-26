# Appeals Service - Manual Testing Guide

## Getting Started - Docker Compose

### 1. Build the Application

```bash
./mvnw clean package -DskipTests
```

This compiles the Java code and packages it into a JAR file.

### 2. Start All Services

```bash
docker-compose up -d
```

This starts:
- **MongoDB** (replica set on port 27017)
- **Mongo Express** (web UI on port 8081)
- **Appeals Service** (Quarkus app on port 8080)

### 3. Check Service Status

```bash
# View all running containers
docker-compose ps

# Follow logs for the appeals service
docker logs -f claim-service

# View all service logs
docker-compose logs -f
```

### 4. Stop Services

```bash
# Stop all services (keeps data)
docker-compose down

# Stop all services and remove volumes (fresh start)
docker-compose down -v
```

### 5. Rebuild After Code Changes

```bash
# Rebuild the JAR
./mvnw package -DskipTests

# Rebuild and restart just the appeals service
docker-compose build claim-service
docker-compose up -d claim-service

# Or rebuild everything
docker-compose down
docker-compose up -d --build
```

### 6. Verify Services Are Running

Once services are up, verify:

```bash
# Check health endpoint
curl http://localhost:8080/q/health

# Check MongoDB is accessible
curl http://localhost:8081  # Mongo Express UI
```

---

## MongoDB Web UI

**Mongo Express** is now running at: http://localhost:8081

- **Username**: admin
- **Password**: admin123

Navigate to `appeals_db` database to view collections:
- **claims** - Denied claim intake
- **cases** - Active appeal work packages
- **events** - Append-only timeline (chat, status changes, tool runs)
- **sequences** - Monotonic offset counters

**Alternative**: Use MongoDB Compass (desktop app) to connect to `mongodb://localhost:27017/?replicaSet=rs0`

---

## 🔥 SSE Stream Behavior

**Important:** When you connect to an SSE stream endpoint, you receive:
1. ✅ **ALL existing data** for that resource (cases or events)
2. ✅ **Real-time updates** as new changes occur via MongoDB change streams

If you disconnect and reconnect, you get **ALL data again** (full replay from the beginning).

This is different from offset-based resumption systems. There's no "resume from position" - every connection replays the full dataset.

---

## 🔥 Multi-Terminal SSE Streaming Test

This is the **recommended way** to test real-time streaming functionality.

### 6-Step Manual Test Workflow

#### **Step 1: Terminal 1 - Start Cases Stream**
Start monitoring ALL cases (existing + new):

```bash
curl -N http://localhost:8080/api/v1/stream/cases
```

**Expected:**
- SSE connection established
- If any cases exist in the database, they will immediately stream out
- Stream stays open, waiting for new cases

---

#### **Step 2: Terminal 3 - Create Denied Claim**
In a separate terminal, create a denied claim (triggers auto-case creation):

```bash
curl -X POST http://localhost:8080/api/v1/claims \
  -H "Content-Type: application/json" \
  -d '{
    "payerId": "PAYER001",
    "memberId": "MEM123",
    "providerId": "PROV456",
    "denied": true
  }' | jq .
```

**Expected in Terminal 1:**
- You'll immediately see a `StreamCasesResponse` with the new case streaming in real-time!
```json
data:{"upsert":{"caseName":"cases/68fd5bd51d9122ba48fccfe4","state":"PROCESSING",...}}
```

---

#### **Step 3: Terminal 2 - Start Events Stream**
Copy the case ID from Terminal 1 output and start monitoring ALL events for that case:

```bash
# IMPORTANT: Replace with the ACTUAL case ID from Terminal 1 output!
# Example: If Terminal 1 shows "caseName":"cases/68fd1234abcd5678"
# then use: CASE_ID="cases/68fd76e2e5d5a6c3e812cc86"
CASE_ID="cases/YOUR_ACTUAL_CASE_ID_HERE"

curl -N "http://localhost:8080/api/v1/stream/events?name=$CASE_ID"
```

**Expected in Terminal 2:**
- SSE connection established
- You'll immediately see the initial `STATUS_CHANGE` event (created when case was auto-created)
```json
data:{"event":{"name":"cases/.../events/...","statusChange":{"to":"PROCESSING"}}}
```
- Stream stays open, waiting for new events

---

#### **Step 4: Terminal 3 - Create Chat Message Event**
Now create events and watch Terminal 2 receive them in real-time!

```bash
# Use the CASE_ID from Step 3
curl -X POST http://localhost:8080/api/v1/events \
  -H "Content-Type: application/json" \
  -d "{
    \"caseName\": \"$CASE_ID\",
    \"visibility\": \"AUDIT\",
    \"chatMessage\": {
      \"role\": \"PROVIDER\",
      \"text\": \"Uploading additional medical records as requested\"
    }
  }" | jq .
```

**Expected in Terminal 2:**
- Chat message appears in real-time!
```json
data:{"event":{"chatMessage":{"role":"PROVIDER","text":"Uploading additional..."}}}
```

---

#### **Step 5: Terminal 3 - Create More Events**
Create multiple events to build up the timeline:

**Status Change Event:**
```bash
curl -X POST http://localhost:8080/api/v1/events \
  -H "Content-Type: application/json" \
  -d "{
    \"caseName\": \"$CASE_ID\",
    \"visibility\": \"AUDIT\",
    \"statusChange\": {
      \"from\": \"PROCESSING\",
      \"to\": \"PENDING_PROVIDER\"
    }
  }" | jq .
```

**Note Event:**
```bash
curl -X POST http://localhost:8080/api/v1/events \
  -H "Content-Type: application/json" \
  -d "{
    \"caseName\": \"$CASE_ID\",
    \"visibility\": \"DEBUG\",
    \"note\": {
      \"text\": \"Internal note: Case requires clinical review\"
    }
  }" | jq .
```

**Expected in Terminal 2:**
- Each event appears in real-time as you create them
- You should now have 4 total events: 1 initial STATUS_CHANGE + 3 new events

---

#### **Step 6: Test Reconnection - Verify "Replay All" Behavior**

This validates that disconnecting and reconnecting gives you ALL data again.

**In Terminal 2:**
1. Press `Ctrl+C` to stop the events stream
2. Wait 2 seconds
3. Restart the same stream:
```bash
curl -N "http://localhost:8080/api/v1/stream/events?name=$CASE_ID"
```

**Expected:**
- You'll see **ALL 4 events** replay from the beginning (offset 1, 2, 3, 4)
- Not just new events - the ENTIRE timeline replays
- This confirms the "replay-all" behavior

**Verify in Terminal 1 (Cases Stream):**
1. Press `Ctrl+C` to stop the cases stream
2. Restart it:
```bash
curl -N http://localhost:8080/api/v1/stream/cases
```

**Expected:**
- ALL existing cases replay (including the one you created in Step 2)
- Stream stays open for new cases

---

### 🤖 Automated Multi-Terminal Workflow

If you prefer automation, use this script in **Terminal 3** to auto-extract IDs:

```bash
#!/bin/bash

echo "=== Creating Denied Claim ==="
CLAIM_JSON=$(curl -s -X POST http://localhost:8080/api/v1/claims \
  -H "Content-Type: application/json" \
  -d '{"payerId":"PAYER_AUTO","memberId":"MEM_AUTO","providerId":"PROV_AUTO","denied":true}')

CLAIM_ID=$(echo "$CLAIM_JSON" | jq -r '.name')
echo "✓ Created claim: $CLAIM_ID"

# Wait for auto-case creation
sleep 1

echo "=== Finding Auto-Created Case ==="
CASE_JSON=$(curl -s "http://localhost:8080/api/v1/cases" | jq ".cases[] | select(.claim==\"$CLAIM_ID\")")
CASE_ID=$(echo "$CASE_JSON" | jq -r '.name')
ETAG=$(echo "$CASE_JSON" | jq -r '.etag')
echo "✓ Found case: $CASE_ID"
echo "✓ Current ETag: $ETAG"

echo ""
echo "=== Now you can use these in Terminal 2: ==="
echo "CASE_ID=\"$CASE_ID\""
echo ""
echo "=== Creating Events ==="

echo "Creating chat message event..."
curl -s -X POST http://localhost:8080/api/v1/events \
  -H "Content-Type: application/json" \
  -d "{\"caseName\":\"$CASE_ID\",\"visibility\":\"AUDIT\",\"chatMessage\":{\"role\":\"PROVIDER\",\"text\":\"Auto-generated test message\"}}" | jq '.name'

echo "Creating status change event..."
curl -s -X POST http://localhost:8080/api/v1/events \
  -H "Content-Type: application/json" \
  -d "{\"caseName\":\"$CASE_ID\",\"visibility\":\"AUDIT\",\"statusChange\":{\"from\":\"PROCESSING\",\"to\":\"PENDING_PROVIDER\"}}" | jq '.name'

echo ""
echo "✅ Check Terminals 1 & 2 for real-time updates!"
```

---

## REST API Testing with curl

Base URL: `http://localhost:8080/api/v1`

### 1. CREATE Claim (Auto-Creates Case if Denied)

**Create a denied claim (triggers auto-case creation):**
```bash
curl -X POST http://localhost:8080/api/v1/claims \
  -H "Content-Type: application/json" \
  -d '{
    "payerId": "PAYER001",
    "memberId": "MEM123",
    "providerId": "PROV456",
    "denied": true
  }' | jq .
```

**Expected Response:**
```json
{
  "name": "claims/68fd55efd1583332b3d2e6d5",
  "payerId": "PAYER001",
  "memberId": "MEM123",
  "providerId": "PROV456",
  "denied": true,
  "createTime": "2025-10-25T22:57:51.239Z",
  "updateTime": "2025-10-25T22:57:51.239Z"
}
```

**Verify Auto-Created Case:**
```bash
curl http://localhost:8080/api/v1/cases | jq '.cases[] | select(.claim=="claims/68fd55efd1583332b3d2e6d5")'
```

**Expected:**
```json
{
  "name": "cases/68fd55efd1583332b3d2e6d6",
  "claim": "claims/68fd55efd1583332b3d2e6d5",
  "state": "PROCESSING",
  "summary": "Appeal for denied claim claims/68fd55efd1583332b3d2e6d5",
  "createTime": "2025-10-25T22:57:51.345Z",
  "updateTime": "2025-10-25T22:57:51.345Z",
  "etag": "PROCESSING-1761433071345-0"
}
```

**Verify Auto-Created Event:**
```bash
curl "http://localhost:8080/api/v1/events?filter=case_name=cases/68fd55efd1583332b3d2e6d6" | jq .
```

**Expected:**
```json
{
  "events": [
    {
      "name": "cases/68fd55efd1583332b3d2e6d6/events/68fd55efd1583332b3d2e6d7",
      "caseName": "cases/68fd55efd1583332b3d2e6d6",
      "offset": "1",
      "createTime": "2025-10-25T22:57:51.358Z",
      "visibility": "AUDIT",
      "statusChange": {
        "to": "PROCESSING"
      }
    }
  ]
}
```

**Create a non-denied claim (no auto-case):**
```bash
curl -X POST http://localhost:8080/api/v1/claims \
  -H "Content-Type: application/json" \
  -d '{
    "payerId": "PAYER002",
    "memberId": "MEM456",
    "providerId": "PROV789",
    "denied": false
  }' | jq .
```

---

### 2. GET Claim

```bash
curl http://localhost:8080/api/v1/claims/68fd55efd1583332b3d2e6d5 | jq .
```

---

### 3. LIST Claims

**List all claims:**
```bash
curl http://localhost:8080/api/v1/claims | jq .
```

**List with pagination:**
```bash
curl "http://localhost:8080/api/v1/claims?page_size=10" | jq .
```

**Expected Response:**
```json
{
  "claims": [
    {
      "name": "claims/68fd55efd1583332b3d2e6d5",
      "payerId": "PAYER001",
      "memberId": "MEM123",
      "providerId": "PROV456",
      "denied": true,
      "createTime": "2025-10-25T22:57:51.239Z",
      "updateTime": "2025-10-25T22:57:51.239Z"
    }
  ],
  "nextPageToken": "1"
}
```

---

### 4. CREATE Case (Manual)

```bash
curl -X POST http://localhost:8080/api/v1/cases \
  -H "Content-Type: application/json" \
  -d '{
    "claim": "claims/68fd55efd1583332b3d2e6d5",
    "state": "PROCESSING",
    "summary": "Manually created case for testing"
  }' | jq .
```

---

### 5. GET Case

```bash
curl http://localhost:8080/api/v1/cases/68fd55efd1583332b3d2e6d6 | jq .
```

---

### 6. LIST Cases

```bash
curl http://localhost:8080/api/v1/cases | jq .
```

---

### 7. PATCH Case (with Optimistic Locking)

**Update case state with ETag:**
```bash
# First get current ETag
CASE_ID="68fd55efd1583332b3d2e6d6"
ETAG=$(curl -s "http://localhost:8080/api/v1/cases/$CASE_ID" | jq -r '.etag')

echo "Current ETag: $ETAG"

# Update with ETag
curl -X PATCH "http://localhost:8080/api/v1/cases/$CASE_ID?if_match=$ETAG" \
  -H "Content-Type: application/json" \
  -d '{
    "state": "PENDING_PROVIDER",
    "summary": "Waiting for provider response"
  }' | jq .
```

**Update specific fields with field mask:**
```bash
curl -X PATCH "http://localhost:8080/api/v1/cases/$CASE_ID?if_match=$ETAG&update_mask=summary" \
  -H "Content-Type: application/json" \
  -d '{
    "summary": "Updated summary only"
  }' | jq .
```

**Test ETag mismatch (concurrent modification):**
```bash
# Try to update with old ETag
curl -X PATCH "http://localhost:8080/api/v1/cases/$CASE_ID?if_match=OLD_ETAG_HERE" \
  -H "Content-Type: application/json" \
  -d '{
    "state": "PROCESSING"
  }'
```

**Expected:** HTTP 409 Conflict - "Concurrent modification detected"

---

### 8. CREATE Event (Polymorphic Payloads)

**Chat Message Event:**
```bash
CASE_NAME="cases/68fd55efd1583332b3d2e6d6"

curl -X POST http://localhost:8080/api/v1/events \
  -H "Content-Type: application/json" \
  -d "{
    \"caseName\": \"$CASE_NAME\",
    \"visibility\": \"AUDIT\",
    \"chatMessage\": {
      \"role\": \"PROVIDER\",
      \"text\": \"We have reviewed the case and are submitting additional documentation.\"
    }
  }" | jq .
```

**Status Change Event:**
```bash
curl -X POST http://localhost:8080/api/v1/events \
  -H "Content-Type: application/json" \
  -d "{
    \"caseName\": \"$CASE_NAME\",
    \"visibility\": \"AUDIT\",
    \"statusChange\": {
      \"from\": \"PROCESSING\",
      \"to\": \"PENDING_PROVIDER\"
    }
  }" | jq .
```

**Note Event:**
```bash
curl -X POST http://localhost:8080/api/v1/events \
  -H "Content-Type: application/json" \
  -d "{
    \"caseName\": \"$CASE_NAME\",
    \"visibility\": \"DEBUG\",
    \"note\": {
      \"text\": \"Internal review: case requires additional clinical documentation\"
    }
  }" | jq .
```

**Tool Run Event:**
```bash
curl -X POST http://localhost:8080/api/v1/events \
  -H "Content-Type: application/json" \
  -d "{
    \"caseName\": \"$CASE_NAME\",
    \"runId\": \"run-123\",
    \"stepSeq\": 1,
    \"visibility\": \"AUDIT\",
    \"toolRun\": {
      \"tool\": \"medical_code_lookup\",
      \"inputJson\": \"{\\\"code\\\": \\\"99213\\\"}\",
      \"outputRef\": \"gs://bucket/output.json\",
      \"latencyMs\": 1500,
      \"status\": \"SUCCESS\"
    }
  }" | jq .
```

---

### 9. GET Event

```bash
curl http://localhost:8080/api/v1/events/68fd55efd1583332b3d2e6d7 | jq .
```

---

### 10. LIST Events (with Case Filter)

**List all events for a case:**
```bash
CASE_NAME="cases/68fd55efd1583332b3d2e6d6"

curl "http://localhost:8080/api/v1/events?filter=case_name=$CASE_NAME" | jq .
```

**List with pagination (using offset as page token):**
```bash
curl "http://localhost:8080/api/v1/events?filter=case_name=$CASE_NAME&page_size=10&page_token=0" | jq .
```

**Expected Response:**
```json
{
  "events": [
    {
      "name": "cases/68fd55efd1583332b3d2e6d6/events/68fd55efd1583332b3d2e6d7",
      "caseName": "cases/68fd55efd1583332b3d2e6d6",
      "offset": "1",
      "createTime": "2025-10-25T22:57:51.358Z",
      "visibility": "AUDIT",
      "statusChange": {
        "to": "PROCESSING"
      }
    },
    {
      "name": "cases/68fd55efd1583332b3d2e6d6/events/68fd5c031d9122ba48fccfe6",
      "caseName": "cases/68fd55efd1583332b3d2e6d6",
      "offset": "3",
      "createTime": "2025-10-25T23:23:47.089Z",
      "visibility": "AUDIT",
      "chatMessage": {
        "role": "PROVIDER",
        "text": "We have reviewed the case..."
      }
    }
  ],
  "nextPageToken": "3"
}
```

---

## Case State Values

- `STATE_UNSPECIFIED` - Default/unset
- `PROCESSING` - Under review
- `PENDING_PROVIDER` - Waiting for provider input
- `PENDING_PAYER` - Waiting for payer response
- `APPROVED` - Appeal approved
- `DENIED` - Appeal denied
- `WITHDRAWN` - Provider withdrew appeal

## Event Visibility Values

- `VISIBILITY_UNSPECIFIED` - Default
- `AUDIT` - Visible in audit trail
- `DEBUG` - Internal debugging only

## Chat Message Roles

- `ROLE_UNSPECIFIED`
- `PROVIDER` - Healthcare provider
- `PAYER` - Insurance payer
- `AGENT` - AI agent
- `SYSTEM` - Automated system

## Tool Run Status Values

- `STATUS_UNSPECIFIED`
- `SUCCESS` - Tool completed successfully
- `ERROR` - Tool failed with error
- `TIMEOUT` - Tool execution timed out

---

## Helper Commands

### Extract IDs from responses:
```bash
# Save claim ID
CLAIM_ID=$(curl -s -X POST http://localhost:8080/api/v1/claims \
  -H "Content-Type: application/json" \
  -d '{
    "payerId": "PAYER001",
    "memberId": "MEM123",
    "providerId": "PROV456",
    "denied": true
  }' | jq -r '.name' | cut -d'/' -f2)

echo "Created claim: $CLAIM_ID"

# Find auto-created case
CASE_ID=$(curl -s http://localhost:8080/api/v1/cases | jq -r ".cases[] | select(.claim==\"claims/$CLAIM_ID\") | .name" | cut -d'/' -f2)

echo "Auto-created case: $CASE_ID"
```

### Monitor SSE with timestamps:
```bash
curl -N http://localhost:8080/api/v1/stream/cases | while IFS= read -r line; do
  echo "[$(date '+%Y-%m-%d %H:%M:%S')] $line"
done
```

### Pretty print with jq:
```bash
curl -s http://localhost:8080/api/v1/cases | jq .
```

---

## Complete Workflow Test

```bash
#!/bin/bash

echo "=== Appeals Service - Complete Workflow Test ==="

# 1. Create denied claim (auto-creates case + event)
echo -e "\n[1] Creating denied claim..."
CLAIM_RESPONSE=$(curl -s -X POST http://localhost:8080/api/v1/claims \
  -H "Content-Type: application/json" \
  -d '{
    "payerId": "PAYER_WORKFLOW_TEST",
    "memberId": "MEM_WORKFLOW",
    "providerId": "PROV_WORKFLOW",
    "denied": true
  }')

CLAIM_ID=$(echo $CLAIM_RESPONSE | jq -r '.name' | cut -d'/' -f2)
echo "✓ Created claim: claims/$CLAIM_ID"

# 2. Verify auto-created case
sleep 1
echo -e "\n[2] Verifying auto-created case..."
CASE_RESPONSE=$(curl -s http://localhost:8080/api/v1/cases | jq ".cases[] | select(.claim==\"claims/$CLAIM_ID\")")
CASE_ID=$(echo $CASE_RESPONSE | jq -r '.name' | cut -d'/' -f2)
echo "✓ Auto-created case: cases/$CASE_ID"
echo $CASE_RESPONSE | jq '{name, state, summary, etag}'

# 3. Verify auto-created event
echo -e "\n[3] Verifying auto-created STATUS_CHANGE event..."
curl -s "http://localhost:8080/api/v1/events?filter=case_name=cases/$CASE_ID" | jq '.events[0] | {name, statusChange}'

# 4. Update case
echo -e "\n[4] Updating case to PENDING_PROVIDER..."
ETAG=$(echo $CASE_RESPONSE | jq -r '.etag')
curl -s -X PATCH "http://localhost:8080/api/v1/cases/$CASE_ID?if_match=$ETAG" \
  -H "Content-Type: application/json" \
  -d '{
    "state": "PENDING_PROVIDER",
    "summary": "Waiting for provider documentation"
  }' | jq '{name, state, summary, etag}'

# 5. Create chat message event
echo -e "\n[5] Creating chat message event..."
curl -s -X POST http://localhost:8080/api/v1/events \
  -H "Content-Type: application/json" \
  -d "{
    \"caseName\": \"cases/$CASE_ID\",
    \"visibility\": \"AUDIT\",
    \"chatMessage\": {
      \"role\": \"PROVIDER\",
      \"text\": \"Submitting additional medical records for review\"
    }
  }" | jq '{name, chatMessage}'

# 6. Create status change event
echo -e "\n[6] Creating status change event..."
curl -s -X POST http://localhost:8080/api/v1/events \
  -H "Content-Type: application/json" \
  -d "{
    \"caseName\": \"cases/$CASE_ID\",
    \"visibility\": \"AUDIT\",
    \"statusChange\": {
      \"from\": \"PENDING_PROVIDER\",
      \"to\": \"PROCESSING\"
    }
  }" | jq '{name, statusChange}'

# 7. List all events for case
echo -e "\n[7] Listing all events for case..."
curl -s "http://localhost:8080/api/v1/events?filter=case_name=cases/$CASE_ID" | jq '.events | length'
curl -s "http://localhost:8080/api/v1/events?filter=case_name=cases/$CASE_ID" | jq '.events[] | {offset, visibility, type: (if .chatMessage then "CHAT" elif .statusChange then "STATUS" elif .note then "NOTE" else "OTHER" end)}'

echo -e "\n=== Workflow Complete ==="
echo "Claim ID: $CLAIM_ID"
echo "Case ID: $CASE_ID"
```

---

## Error Cases Testing

### Missing Required Fields

**Missing payerId:**
```bash
curl -X POST http://localhost:8080/api/v1/claims \
  -H "Content-Type: application/json" \
  -d '{
    "memberId": "MEM123",
    "providerId": "PROV456",
    "denied": true
  }'
```
Expected: HTTP 400 - "payer_id is required"

**Missing case name in event:**
```bash
curl -X POST http://localhost:8080/api/v1/events \
  -H "Content-Type: application/json" \
  -d '{
    "visibility": "AUDIT",
    "chatMessage": {
      "role": "PROVIDER",
      "text": "Test"
    }
  }'
```
Expected: HTTP 400 - "case_name is required"

### Invalid Case Reference

**Create event for non-existent case:**
```bash
curl -X POST http://localhost:8080/api/v1/events \
  -H "Content-Type: application/json" \
  -d '{
    "caseName": "cases/nonexistent123",
    "visibility": "AUDIT",
    "note": {
      "text": "Test"
    }
  }'
```
Expected: HTTP 404 - "Case not found"

### ETag Mismatch

**Update with wrong ETag:**
```bash
curl -X PATCH "http://localhost:8080/api/v1/cases/68fd55efd1583332b3d2e6d6?if_match=WRONG_ETAG" \
  -H "Content-Type: application/json" \
  -d '{
    "state": "PROCESSING"
  }'
```
Expected: HTTP 409 - "Concurrent modification detected - ETag mismatch"
