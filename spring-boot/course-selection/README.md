# 选课

Course-selection HTTP API. H2, JPA, validation, and rules for seats, credits, and time slots.

## 做什么

学生选课。一门课有学分、容量和上课时间（`MON-1` 这种，周一第 1 节，节次 1 到 12）。选课要同时满足：

- 没选过这门课
- 已选学分加上这门课不超过学生的上限（创建学生时不填，默认 20，最大 40）
- 这个时间段还没有别的已选课
- 课程人数还没到容量

退课会把名额和学分还回去。

两个人同时抢最后一个名额，或者同一个人同时选两门把学分顶破的课，只会有一个成功。选课和退课都是先锁学生行、再锁课程行（`SELECT ... FOR UPDATE`），容量、学分、时间冲突都在这两把锁里面判断。锁的顺序固定，避免互相死等。

## 怎么跑

```bash
mvn test
```

起服务：

```bash
mvn spring-boot:run
```

默认端口 8080，数据库是内存里的 H2，进程停了数据就没了。

```bash
curl -s localhost:8080/api/students -H 'content-type: application/json' \
  -d '{"studentNo":"20210001","name":"周航","maxCredits":12}'

curl -s localhost:8080/api/courses -H 'content-type: application/json' \
  -d '{"code":"NAV201","title":"航海学","credits":3,"capacity":40,"timeSlot":"MON-1"}'

curl -s localhost:8080/api/enrollments -H 'content-type: application/json' \
  -d '{"studentId":1,"courseId":1}'
```

学号是 8 到 12 位数字。课程号是 2 到 8 个大写字母加 3 位数字，比如 `CS101`、`NAV201`。

## 接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/students` | 建学生，201 |
| GET | `/api/students/{id}` | 学生和已选学分 |
| GET | `/api/students/{id}/courses` | 这个学生的课，按课程号排序 |
| DELETE | `/api/students/{id}/courses/{courseId}` | 退课，204 |
| POST | `/api/courses` | 建课，201 |
| GET | `/api/courses` | 全部课和已选人数 |
| GET | `/api/courses/{id}` | 一门课 |
| POST | `/api/enrollments` | 选课，201 |

冲突时 HTTP 409，正文里的 `error` 是 `ALREADY_ENROLLED`、`COURSE_FULL`、`CREDIT_LIMIT`、`TIME_CONFLICT` 或 `DUPLICATE`。没有这个学生或课程是 404 `NOT_FOUND`。字段不合法是 400 `VALIDATION`，`fields` 里是每个字段的原因。

## 测试

`CourseSelectionTest` 用随机端口把服务真正拉起来，覆盖校验、重复选课、容量、学分刚好顶满、时间冲突、退课后再选，以及两个并发请求抢一个名额、同一个学生并发选两门超学分的课。
