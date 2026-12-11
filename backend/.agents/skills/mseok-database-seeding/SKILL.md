---
name: mseok-database-seeding
description: "개발·테스트·스테이징 DB에 현실적이고 재현 가능한 테스트 데이터를 채운다. DB 초기 데이터 생성을 요청하거나 작업에 필요한 입력을 제공했을 때 사용한다."
license: MIT
metadata:
  author: AI Agent Skills Community
  version: 1.0.0
---

> 프로젝트 배포본입니다. 설치본을 바탕으로 팀 호출 이름과 해당 경로를 조정했습니다.

# 데이터베이스 세팅

이 기능을 통해 AI 에이전트는 개발, 테스트, 스테이징 환경을 위해 데이터베이스에 실제적인 테스트 데이터를 생성하고 삽입할 수 있습니다. AI 에이전트는 결정론적 생성기나 faker 라이브러리를 사용하여 idempotent 셀링 스크립트를 생성합니다. 또한, 관계형 데이터를 올바른 외래 키 순서로 처리하며, 환경에 맞는 셀링 프로파일을 지원합니다(최소한의 개발용 데이터와 대규모 부하 테스트용 데이터). 그리고 데이터가 중복되지 않도록 반복적으로 셀링 작업을 수행할 수 있습니다.

## 작업 절차

1. **대상 스키마 분석:** 데이터베이스의 스키마를 살펴보고, 모든 테이블, 그 안에 있는 열들, 데이터 타입, 제약 조건들(NOT NULL, UNIQUE, CHECK, 외부 키 등), 그리고 테이블들 간의 관계를 파악합니다. 외부 키 의존성에 맞게 데이터를 올바르게 삽입하는 순서를 결정해야 합니다. 즉, 자식 테이블보다 부모 테이블을 먼저 생성해야 합니다.

2. **시드 데이터 전략을 설계하세요:** 사용 사례에 따라 적절한 방법을 선택하세요. 재현 가능한 테스트 세트를 위해 고정된 시드 값을 사용하는 결정적 데이터를 활용하세요. 현실적인 개발 데이터를 생성하기 위해 faker 기반의 데이터 생성 기술을 사용하세요. 실제 데이터 분포가 필요한 스테이징 환경에서는 익명화된 프로덕션 스냅샷을 사용하세요. 각 테이블에 필요한 데이터의 양을 정의하세요.

3. **시드 스크립트 생성:** 프로젝트의 언어(Python, JavaScript, SQL 등)로 시드 스크립트를 작성하여, 모든 스키마 제약 조건을 만족하는 데이터를 생성합니다. 현실적인 이름, 이메일, 주소, 날짜 등을 생성하기 위해 Faker 라이브러리나 유사한 도구를 사용하세요. 고유한 값을 생성하거나 시퀀스 기반의 패턴을 사용하여 고유성을 처리합니다. 삽입 작업은 트랜잭션 내에서 수행하여 일관성을 보장합니다.

4. **동등성 보장:** 스크립트가 안전하게 다시 실행될 수 있도록 설계해야 합니다. INSERT ON CONFLICT DO NOTHING이나 UPSERT 패턴, 또는 트랜스크롯 후 삽입 전략을 사용하십시오. 데이터를 삽입하기 전에 기존 데이터가 없는지 확인하여 중복이나 제약 조건 위반을 방지해야 합니다.

5. **환경별 프로필 지원:** 다양한 종류의 프로필을 생성할 수 있습니다. 로컬 개발용으로는 작은 데이터셋(각 테이블당 10~50개의 레코드)을 사용하고, 통합 테스트용으로는 중간 크기의 데이터셋(1,000~10,000개의 레코드)을 사용하며, 성능 테스트용으로는 큰 데이터셋(100K+개의 레코드)을 사용합니다. 프로필은 환경 변수나 명령줄 인수를 통해 제어할 수 있습니다.

6. **실행 및 확인:** 대상 데이터베이스에서 씨드 스크립트를 실행하여 행 수가 예상과 일치하는지 확인합니다. 또한, 모든 외래 키가 존재하는 행을 참조하고 있는지 확인하여 관계형 구조의 무결성을 확인합니다. 각 테이블별로 행 수를 기록합니다.

## 지원되는 기술들

- **파이썬:** Faker, Factory Boy, SQLAlchemy, psycopg2
- JavaScript/TypeScript:** @faker-js/faker, Prisma 시드 파일, Knex 시드 파일, TypeORM
- **SQL:** 원시 INSERT 문장, CSV 파일에서의 데이터 복사
- **Ruby:** FactoryBot, Faker 젬, Rails db:seed
- **프레임워크:** Django의 Fixtures, Laravel의 Seeders, Rails의 seeds.rb

## 사용 방법

데이터베이스 스키마를 제공하거나, 마이그레이션 파일을 참조해 주세요. 또한, 대상 환경과 원하는 데이터 양도 명시해 주세요. 에이전트는 모든 제약 조건과 관계를 준수하는 완전한 시드 스크립트를 생성할 것입니다. 특정 데이터 특성에 대한 요청도 가능합니다(예: “여러 시간대의 사용자들을 포함하거나, 지난 12개월 동안의 주문들을 생성하기”).

## 예시

### 예시 1: Faker를 사용하는 Python 시드 스크립트

**요청:** 개발을 위해 사용자, 제품, 주문 정보가 포함된 PostgreSQL 데이터베이스를 생성해 주세요.

```python
"""seed.py — Seed development database with realistic test data."""
import random
from datetime import datetime, timedelta
from faker import Faker
import psycopg2

fake = Faker()
Faker.seed(42)  # Deterministic output for reproducibility
random.seed(42)

DB_CONFIG = {
    "host": "localhost",
    "port": 5432,
    "dbname": "dev_db",
    "user": "dev_user",
    "password": "dev_password",
}

NUM_USERS = 50
NUM_PRODUCTS = 30
NUM_ORDERS = 100


def seed():
    conn = psycopg2.connect(**DB_CONFIG)
    cur = conn.cursor()

    # Seed users
    user_ids = []
    for _ in range(NUM_USERS):
        cur.execute(
            """INSERT INTO users (email, password_hash, full_name, created_at)
               VALUES (%s, %s, %s, %s)
               ON CONFLICT (email) DO NOTHING
               RETURNING id""",
            (
                fake.unique.email(),
                fake.sha256(),
                fake.name(),
                fake.date_time_between(start_date="-2y", end_date="now"),
            ),
        )
        row = cur.fetchone()
        if row:
            user_ids.append(row[0])

    # Seed products
    product_ids = []
    for i in range(NUM_PRODUCTS):
        cur.execute(
            """INSERT INTO products (name, description, price, stock_quantity, sku)
               VALUES (%s, %s, %s, %s, %s)
               ON CONFLICT (sku) DO NOTHING
               RETURNING id""",
            (
                fake.catch_phrase(),
                fake.paragraph(nb_sentences=3),
                round(random.uniform(9.99, 499.99), 2),
                random.randint(0, 500),
                f"SKU-{i+1:05d}",
            ),
        )
        row = cur.fetchone()
        if row:
            product_ids.append(row[0])

    # Seed orders with order items
    statuses = ["pending", "confirmed", "shipped", "delivered"]
    for _ in range(NUM_ORDERS):
        user_id = random.choice(user_ids)
        status = random.choice(statuses)
        items = random.sample(product_ids, k=random.randint(1, 5))
        total = 0.0

        cur.execute(
            """INSERT INTO orders (user_id, status, total_amount, shipping_address, ordered_at)
               VALUES (%s, %s, 0, %s, %s) RETURNING id""",
            (user_id, status, fake.address(), fake.date_time_between("-1y", "now")),
        )
        order_id = cur.fetchone()[0]

        for pid in items:
            qty = random.randint(1, 4)
            price = round(random.uniform(9.99, 499.99), 2)
            total += qty * price
            cur.execute(
                """INSERT INTO order_items (order_id, product_id, quantity, unit_price)
                   VALUES (%s, %s, %s, %s)""",
                (order_id, pid, qty, price),
            )

        cur.execute(
            "UPDATE orders SET total_amount = %s WHERE id = %s", (round(total, 2), order_id)
        )

    conn.commit()
    cur.close()
    conn.close()
    print(f"Seeded {len(user_ids)} users, {len(product_ids)} products, {NUM_ORDERS} orders.")


if __name__ == "__main__":
    seed()
```

### 예제 2: 실제 테스트 데이터가 포함된 SQL 시드 파일

**요청:** 작은 개발 데이터셋을 위한 간단한 SQL 시드 파일을 생성해 주세요.

```sql
-- seed.sql — Idempotent seed data for local development
-- Run with: psql -U dev_user -d dev_db -f seed.sql

BEGIN;

-- Users
INSERT INTO users (id, email, password_hash, full_name, created_at) VALUES
  (1, 'alice@example.com',  'hash_alice',  'Alice Johnson',  '2024-03-15 09:00:00'),
  (2, 'bob@example.com',    'hash_bob',    'Bob Martinez',   '2024-05-20 14:30:00'),
  (3, 'carol@example.com',  'hash_carol',  'Carol Chen',     '2024-07-01 11:15:00'),
  (4, 'dave@example.com',   'hash_dave',   'Dave Okafor',    '2024-09-10 08:45:00'),
  (5, 'eve@example.com',    'hash_eve',    'Eve Andersson',  '2024-11-28 16:00:00')
ON CONFLICT (id) DO NOTHING;

-- Products
INSERT INTO products (id, name, description, price, stock_quantity, sku) VALUES
  (1, 'Wireless Keyboard',   'Bluetooth mechanical keyboard',  79.99,  150, 'SKU-00001'),
  (2, 'USB-C Hub',           '7-in-1 USB-C docking station',   49.99,  300, 'SKU-00002'),
  (3, 'Noise-Cancelling Headphones', 'Over-ear ANC headphones', 199.99, 75, 'SKU-00003'),
  (4, '4K Monitor',          '27-inch IPS 4K display',         399.99,  40, 'SKU-00004'),
  (5, 'Laptop Stand',        'Adjustable aluminum stand',       34.99, 200, 'SKU-00005')
ON CONFLICT (id) DO NOTHING;

-- Orders
INSERT INTO orders (id, user_id, status, total_amount, shipping_address, ordered_at) VALUES
  (1, 1, 'delivered',  129.98, '123 Oak St, Portland, OR 97201',   '2024-12-01 10:00:00'),
  (2, 2, 'shipped',    199.99, '456 Elm Ave, Austin, TX 78701',    '2025-01-05 14:20:00'),
  (3, 3, 'confirmed',  484.98, '789 Pine Rd, Seattle, WA 98101',   '2025-01-10 09:30:00'),
  (4, 1, 'pending',     49.99, '123 Oak St, Portland, OR 97201',   '2025-01-12 16:45:00')
ON CONFLICT (id) DO NOTHING;

-- Order items
INSERT INTO order_items (id, order_id, product_id, quantity, unit_price) VALUES
  (1, 1, 1, 1, 79.99),
  (2, 1, 2, 1, 49.99),
  (3, 2, 3, 1, 199.99),
  (4, 3, 4, 1, 399.99),
  (5, 3, 5, 1, 34.99),
  (6, 4, 2, 1, 49.99)
ON CONFLICT (id) DO NOTHING;

-- Reset sequences to avoid conflicts with future inserts
SELECT setval('users_id_seq',    (SELECT MAX(id) FROM users));
SELECT setval('products_id_seq', (SELECT MAX(id) FROM products));
SELECT setval('orders_id_seq',   (SELECT MAX(id) FROM orders));
SELECT setval('order_items_id_seq', (SELECT MAX(id) FROM order_items));

COMMIT;
```

## 최선의 방식

- **고정된 랜덤 시드를 설정합니다.** 예를 들어, `Faker.seed(42)`와 같은 값을 사용하여, 테스트 결과가 재현 가능하고, 시드 값에 따른 결과의 차이가 명확하게 나타나도록 합니다.
- **외부 키의 순서를 항상 준수해야 합니다.** 즉, 자식 행보다 부모 행을 먼저 삽입해야 합니다. 제약 조건 위반을 피하기 위해 스크립트를 작성하기 전에 의존 관계 그래프를 미리 파악해 두세요.
- ON CONFLICT DO NOTHING이나 UPSERT 패턴을 사용하여 시드 스크립트를 등가적이게 만들어야 합니다. 시드 스크립트를 두 번 실행해도 동일한 결과가 나와야 하며, 데이터가 중복되거나 오류가 발생해서는 안 됩니다.
- **환경에 따라 세그먼트를 구분합니다.** – 로컬 개발용으로는 작은 크기의 시드 프로파일을 사용하고, CI 통합 테스트용으로는 더 큰 크기의 시드 프로파일을 사용하며, 부하 테스트용으로는 그보다 더 큰 시드 프로파일을 사용합니다. 이 설정은 환경 변수를 통해 제어됩니다.
- 테스트 데이터를 사용하여 프로덕션 데이터베이스를 생성해서는 절대로 안 됩니다. 환경 확인 기능(예: `assert os.environ["ENV"] != "production"`)을 시드 스크립트의 시작 부분에 포함시켜 안전성을 확보해야 합니다.
- 새로운 레코드를 삽입할 때 주키 충돌이 발생하지 않도록, 시드 시 자동 증가된 시퀀스를 재설정해야 합니다. 이때 명시적인 ID를 사용해야 합니다.

## 엣지 케이스

- **Faker와의 고유성 제약 충돌:** Faker는 대규모 데이터셋에서 고유성을 보장하지 않습니다. 중복을 방지하기 위해 `fake.unique.email()`를 사용하거나, 생성된 값에 카운터를 추가해야 합니다. 테스트 실행 사이에는 `fake.unique.clear()`를 사용하여 고유성 추적기를 재설정해야 합니다.
- **원형 외부 키:** 테이블 A가 테이블 B를 참조하고, 테이블 B가 테이블 A를 참조하는 경우, 먼저 nullable FK 열이 있는 행들을 두 테이블에 모두 삽입한 다음, 두 번째 단계에서 FK 값을 업데이트합니다.
- **대규모 셀링 데이터셋 및 성능:** 10,000행 이상을 셀링할 경우, 개별 INSERT 문보다는 대량 삽입 방법을 사용하는 것이 좋습니다(PostgreSQL에서는 COPY, MySQL에서는 LOAD DATA INFILE). 대량 로드 중에는 인덱스와 제약조건을 비활성화한 후, 로드가 끝난 후에 다시 활성화해야 합니다.
- **시간에 따라 변동하는 테스트 데이터:** 애플리케이션의 로직이 특정 날짜에 의존하는 경우(예: “지난 30일 동안의 주문들”), 현재 날짜를 기준으로 날짜를 생성해야 합니다. 그렇지 않으면 고정된 날짜가 변경될 때 문제가 발생할 수 있습니다.
- **바이너리 또는 파일 데이터의 시드 생성:** 업로드된 파일이나 이미지를 참조하는 테이블의 경우, 전체 바이너리 콘텐츠를 생성하려고 하기보다는, 플레이스홀더 파일 경로나 작은 크기의 Base64 인코딩된 테스트 이미지로 시드를 생성하는 것이 좋습니다.
