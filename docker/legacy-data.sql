SET NAMES utf8mb4;
DELETE FROM ticket;
DELETE FROM ask_log;
INSERT INTO ticket(id,question,asker,conversation,channel,status,notify_state,hits,intent,subtype,notice,replied,created_at,resolved_answer,resolved_at,faq_id) VALUES(201,'我们学校食堂那台洗碗机要不要入固','王老师','某校资产服务群','demo','open','skipped','[]','knowledge_question','一般知识提问','【机器人未答上·请人工补充】...',1,'2026-12-17 15:25:25',NULL,NULL,NULL);
INSERT INTO ticket(id,question,asker,conversation,channel,status,notify_state,hits,intent,subtype,notice,replied,created_at,resolved_answer,resolved_at,faq_id) VALUES(202,'入库单什么时候能出？今天要报账','李老师','某校资产服务群','demo','open','skipped','[]','transactional_message','催办进度','【需人工及时回复·机器人未发言】...',0,'2026-12-17 15:33:25',NULL,NULL,NULL);
INSERT INTO ticket(id,question,asker,conversation,channel,status,notify_state,hits,intent,subtype,notice,replied,created_at,resolved_answer,resolved_at,faq_id) VALUES(203,'下周二上午能过来做折旧吗','张老师','某幼儿园资产服务群','demo','open','skipped','[]','transactional_message','约时间','【需人工及时回复·机器人未发言】...',0,'2026-12-17 15:41:25',NULL,NULL,NULL);
INSERT INTO ticket(id,question,asker,conversation,channel,status,notify_state,hits,intent,subtype,notice,replied,created_at,resolved_answer,resolved_at,faq_id) VALUES(204,'我们学校那台洗碗机要不要入固','web','','web','answered','sent','[{"question": "图书要入固定资产吗？入库要什么资料？", "answer": "大批量买、纳入图书馆管理的图书建议入固，按批量入；入库要提供合同清单（总数量、总金额）、二级项目代码、使用人、使用部门、存放地点、验收日期。", "confidence": 0.3866}, {"question": "单价低于1000元的也要入固定资产吗？", "answer": "不一定。单价不到1000元的，看两点：如果是耐用一年以上的大批同类物资，要入固；或者单价600元以上、同批总价超过2万元的大批同类物资，也要入固。既不是大批同类、单价又不到1000的，可以不入固，需要的话补一份不入固说明。", "confidence": 0.383}, {"question": "全额入固的项目，耗材和辅材要一起入固吗？", "answer": "要入。全额入固的项目（政府投资项目、固投项目开办费），清单里的耗材、辅材也一起入固，不单独剔出来。", "confidence": 0.3294}]','knowledge_question','一般知识提问','【机器人未答上·请人工补充】
会话：- ｜ 客户：web ｜ 时间：2026-12-17 15:55:28
原文：我们学校那台洗碗机要不要入固
类型：一般知识提问
机器人已回复：-
原因：知识库未命中 / 置信度低 / 答案冲突
→ 请项目组把标准答案补进知识库，并在群内跟进回复',1,'2026-12-17 15:55:28','我群里回了','2026-12-17 16:04:26',NULL);
INSERT INTO ticket(id,question,asker,conversation,channel,status,notify_state,hits,intent,subtype,notice,replied,created_at,resolved_answer,resolved_at,faq_id) VALUES(205,'入库单什么时候能出','web','','api','open','sent','[]','transactional_message','催办进度','【需人工及时回复·机器人未发言】
会话：- ｜ 客户：web ｜ 时间：2026-12-17 15:57:47
原文：入库单什么时候能出
类型：催办进度
→ 请项目组尽快在群内人工回复，机器人已刻意保持静默',0,'2026-12-17 15:57:47',NULL,NULL,NULL);
INSERT INTO ticket(id,question,asker,conversation,channel,status,notify_state,hits,intent,subtype,notice,replied,created_at,resolved_answer,resolved_at,faq_id) VALUES(206,'我们校长今天不在,明天能来吗','eval','','eval','open','sent','[]','transactional_message','约时间','【需人工及时回复·机器人未发言】
会话：- ｜ 客户：eval ｜ 时间：2026-12-17 16:02:34
原文：我们校长今天不在,明天能来吗
类型：约时间
→ 请项目组尽快在群内人工回复，机器人已刻意保持静默',0,'2026-12-17 16:02:34',NULL,NULL,NULL);
INSERT INTO ticket(id,question,asker,conversation,channel,status,notify_state,hits,intent,subtype,notice,replied,created_at,resolved_answer,resolved_at,faq_id) VALUES(207,'打印机是什么牌子的','eval','','eval','open','sent','[{"question": "系统里怎么计提折旧？", "answer": "系统里：财务处理→资产折旧→计提折旧→选择本月折旧月份→生成明细→下载折旧明细→折旧导出（资产折旧汇总通用版导出）→折旧打印（资产折旧通用版打印）。", "confidence": 0.2758}, {"question": "表11房屋信息核查动作表需要打印吗？怎么填？", "answer": "所有表格都要打印，空白表格一样需要。表11要在系统里核对，核查内容都完成的全部打勾选“是”，经办人签名。", "confidence": 0.2403}, {"question": "报废/处置单需要打印几份？单位意见怎么写？", "answer": "3份PDF的处置单，单位申报意见那里签字盖章就可以，单位意见写“同意”就行，其他明细表不用一起打印。", "confidence": 0.1853}]','knowledge_question','一般知识提问','【机器人未答上·请人工补充】
会话：- ｜ 客户：eval ｜ 时间：2026-12-17 16:02:34
原文：打印机是什么牌子的
类型：一般知识提问
机器人已回复：-
原因：知识库未命中 / 置信度低 / 答案冲突
→ 请项目组把标准答案补进知识库，并在群内跟进回复',1,'2026-12-17 16:02:35',NULL,NULL,NULL);
INSERT INTO ticket(id,question,asker,conversation,channel,status,notify_state,hits,intent,subtype,notice,replied,created_at,resolved_answer,resolved_at,faq_id) VALUES(208,'能不能开发票抬头改一下','eval','','eval','open','sent','[{"question": "维修、更换配件要入固定资产吗？", "answer": "维修、更换配件一般是费用化，不作为固定资产入账；像原设备已经提完折旧、更换金额又没超过原值50%的，就不满足资本化条件。", "confidence": 0.1836}, {"question": "教基数据能帮忙填报吗？", "answer": "可以的，您把截止时间和教基表格发群里，我们帮您整理。", "confidence": 0.1757}, {"question": "管理人填谁？可以填公用吗？", "answer": "管理人不能写公用，要具体到管理部门负责人的姓名，填一位负责人就行。", "confidence": 0.1749}]','knowledge_question','一般知识提问','【机器人未答上·请人工补充】
会话：- ｜ 客户：eval ｜ 时间：2026-12-17 16:02:35
原文：能不能开发票抬头改一下
类型：一般知识提问
机器人已回复：-
原因：知识库未命中 / 置信度低 / 答案冲突
→ 请项目组把标准答案补进知识库，并在群内跟进回复',1,'2026-12-17 16:02:35',NULL,NULL,NULL);
INSERT INTO ticket(id,question,asker,conversation,channel,status,notify_state,hits,intent,subtype,notice,replied,created_at,resolved_answer,resolved_at,faq_id) VALUES(209,'期初余额和年末结转的差异怎么处理','冒烟测试','','api','open','sent','[{"question": "维修、更换配件要入固定资产吗？", "answer": "维修、更换配件一般是费用化，不作为固定资产入账；像原设备已经提完折旧、更换金额又没超过原值50%的，就不满足资本化条件。", "confidence": 0.1218}, {"question": "全额入固的项目，耗材和辅材要一起入固吗？", "answer": "要入。全额入固的项目（政府投资项目、固投项目开办费），清单里的耗材、辅材也一起入固，不单独剔出来。", "confidence": 0.0981}, {"question": "新幼儿园的教玩具没达到入固标准也要入账吗？", "answer": "新幼儿园这边有通知，部分教材和教玩具没达到入固标准，但批量购买、使用时间在一年以上的，也要做资产入账管理；老园不涉及。", "confidence": 0.0883}]','knowledge_question','一般知识提问','【机器人未答上·请人工补充】
会话：- ｜ 客户：冒烟测试 ｜ 时间：2026-12-17 16:04:22
原文：期初余额和年末结转的差异怎么处理
类型：一般知识提问
机器人已回复：-
原因：知识库未命中 / 置信度低 / 答案冲突
→ 请项目组把标准答案补进知识库，并在群内跟进回复',1,'2026-12-17 16:04:23',NULL,NULL,NULL);
INSERT INTO ticket(id,question,asker,conversation,channel,status,notify_state,hits,intent,subtype,notice,replied,created_at,resolved_answer,resolved_at,faq_id) VALUES(210,'我们学校能不能明天派人来做折旧','冒烟测试','','api','open','sent','[]','transactional_message','约时间','【需人工及时回复·机器人未发言】
会话：- ｜ 客户：冒烟测试 ｜ 时间：2026-12-17 16:04:23
原文：我们学校能不能明天派人来做折旧
类型：约时间
→ 请项目组尽快在群内人工回复，机器人已刻意保持静默',0,'2026-12-17 16:04:23',NULL,NULL,NULL);
INSERT INTO ticket(id,question,asker,conversation,channel,status,notify_state,hits,intent,subtype,notice,replied,created_at,resolved_answer,resolved_at,faq_id) VALUES(211,'改好了吗','冒烟测试','','api','open','sent','[]','transactional_message','催办进度','【需人工及时回复·机器人未发言】
会话：- ｜ 客户：冒烟测试 ｜ 时间：2026-12-17 16:04:23
原文：改好了吗
类型：催办进度
→ 请项目组尽快在群内人工回复，机器人已刻意保持静默',0,'2026-12-17 16:04:23',NULL,NULL,NULL);
INSERT INTO ticket(id,question,asker,conversation,channel,status,notify_state,hits,intent,subtype,notice,replied,created_at,resolved_answer,resolved_at,faq_id) VALUES(212,'能不能明天下午过来做折旧','web','','api','open','sent','[]','transactional_message','约时间','【需人工及时回复·机器人未发言】
会话：- ｜ 客户：web ｜ 时间：2026-12-17 16:04:23
原文：能不能明天下午过来做折旧
类型：约时间
→ 请项目组尽快在群内人工回复，机器人已刻意保持静默',0,'2026-12-17 16:04:23',NULL,NULL,NULL);
INSERT INTO ticket(id,question,asker,conversation,channel,status,notify_state,hits,intent,subtype,notice,replied,created_at,resolved_answer,resolved_at,faq_id) VALUES(213,'入库单一直没给我,我要投诉','web','','api','open','sent','[]','transactional_message','要求办事','【需人工及时回复·机器人未发言】
会话：- ｜ 客户：web ｜ 时间：2026-12-17 16:04:23
原文：入库单一直没给我,我要投诉
类型：要求办事
→ 请项目组尽快在群内人工回复，机器人已刻意保持静默',0,'2026-12-17 16:04:24',NULL,NULL,NULL);
INSERT INTO ticket(id,question,asker,conversation,channel,status,notify_state,hits,intent,subtype,notice,replied,created_at,resolved_answer,resolved_at,faq_id) VALUES(214,'食堂排烟管道算房屋还是设备','客户老师','测试群','api','answered','sent','[{"question": "什么情况下需要入固定资产？", "answer": "单价1000元以上、能用一年以上的入固。单价没到1000元的，如果耐用时间一年以上、又属于大批同类物资，也要作为固定资产管理；单价600元以上、同类物资批量总价在2万元以上的大批同类物资，同样要入固。", "confidence": 0.1038}, {"question": "表11房屋信息核查动作表需要打印吗？怎么填？", "answer": "所有表格都要打印，空白表格一样需要。表11要在系统里核对，核查内容都完成的全部打勾选“是”，经办人签名。", "confidence": 0.092}, {"question": "安装费、辅材要分摊进资产吗？", "answer": "安装费、辅材这些一般是平摊到对应的设备里，不单独入固。", "confidence": 0.0816}]','knowledge_question','一般知识提问','【机器人未答上·请人工补充】
会话：测试群 ｜ 客户：客户老师 ｜ 时间：2026-12-17 16:04:26
原文：食堂排烟管道算房屋还是设备
类型：一般知识提问
机器人已回复：-
原因：知识库未命中 / 置信度低 / 答案冲突
→ 请项目组把标准答案补进知识库，并在群内跟进回复',1,'2026-12-17 16:04:26','排烟管道属于房屋附属设施，随房屋一起入固。','2026-12-17 16:04:26',NULL);
INSERT INTO ticket(id,question,asker,conversation,channel,status,notify_state,hits,intent,subtype,notice,replied,created_at,resolved_answer,resolved_at,faq_id) VALUES(215,'学校的旗杆算固定资产吗','测试','','api','answered','sent','[]','transactional_message','要求办事','【需人工及时回复·机器人未发言】
会话：- ｜ 客户：测试 ｜ 时间：2026-12-17 16:04:28
原文：学校的旗杆算固定资产吗
类型：要求办事
→ 请项目组尽快在群内人工回复，机器人已刻意保持静默',0,'2026-12-17 16:04:28','','2026-12-17 16:04:28',NULL);
INSERT INTO ticket(id,question,asker,conversation,channel,status,notify_state,hits,intent,subtype,notice,replied,created_at,resolved_answer,resolved_at,faq_id) VALUES(216,'改好了吗','冒烟测试','','api','open','sent','[]','transactional_message','事务性消息','【需人工及时回复·机器人未发言】
会话：- ｜ 客户：冒烟测试 ｜ 时间：2026-12-18 08:57:18
原文：改好了吗
类型：事务性消息
原因：模型判断为事务性消息：模型判断：催办进度
→ 请项目组尽快在群内人工回复',0,'2026-12-18 08:57:18',NULL,NULL,NULL);
INSERT INTO ticket(id,question,asker,conversation,channel,status,notify_state,hits,intent,subtype,notice,replied,created_at,resolved_answer,resolved_at,faq_id) VALUES(217,'办业务我找谁','web','','web','open','sent','[]','transactional_message','事务性消息','【需人工及时回复·机器人未发言】
会话：- ｜ 客户：web ｜ 时间：2026-12-18 09:30:58
原文：办业务我找谁
类型：事务性消息
原因：模型判断为事务性消息：模型判断：询问对接人，需人工安排
→ 请项目组尽快在群内人工回复',0,'2026-12-18 09:30:59',NULL,NULL,NULL);
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1428,'我们学校那台洗碗机要不要入固','',0.3866,'fallback',NULL,0,204,'127.0.0.1','2026-12-17 15:55:28');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1429,'全额入固吗','老师,政府投资项目、固投项目里的开办费,不管金额大小都要全额入固,不按1000元的标准看哈[玫瑰]',0.8229,'llm',34,1,NULL,'127.0.0.1','2026-12-17 15:57:23');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1430,'低于1000需要入固吗','老师,不一定哈。单价不到1000的,如果是耐用一年以上的大批同类物资,或者单价600元以上、同批总价超2万的大批同类物资,就要入固;都不是的话可以不入固,补一份不入固说明就行[玫瑰]',0.9843,'llm',35,1,NULL,'127.0.0.1','2026-12-17 15:57:26');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1431,'资产分类和资产门类怎么区分','老师,资产门类是粗的那层,就是一级分类;资产分类是细的那层,要填末级分类,也就是资产分类名称对应的分类编码[玫瑰]',0.7762,'llm',73,1,NULL,'127.0.0.1','2026-12-17 15:57:29');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1432,'入库需要提供什么资料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期,品牌型号也要提供哈[玫瑰]',0.788,'llm',41,1,NULL,'127.0.0.1','2026-12-17 15:57:31');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1433,'资产月报几号前要报','老师,资产月报每月8号前完成报送哈,用当月的资产负债表来填,负债表出来后麻烦下载发群里[玫瑰]',0.7939,'llm',54,1,NULL,'127.0.0.1','2026-12-17 15:57:46');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1434,'我们学校那台洗碗机要不要入固','',0.3866,'fallback',NULL,0,204,'127.0.0.1','2026-12-17 15:57:46');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1435,'入库单什么时候能出','',0,'silent',NULL,0,205,'127.0.0.1','2026-12-17 15:57:47');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1436,'老师辛苦了','',0,'silent_irrelevant',NULL,0,NULL,'127.0.0.1','2026-12-17 15:57:47');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1437,'全额入固吗','政府投资项目、固投项目里的开办费,不管金额大小都要全额入固,不按1000元的标准看。',0.8229,'faq',34,1,NULL,'','2026-12-17 15:58:11');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1438,'入库需要提供什么资料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期,品牌型号也要提供哈[玫瑰]',0.788,'llm',41,1,NULL,'','2026-12-17 15:59:12');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1439,'资产入库要交哪些材料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期[玫瑰]',0.881,'llm',41,1,NULL,'','2026-12-17 15:59:23');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1440,'入库要准备什么','老师,入库要准备合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期哈[玫瑰]',0.758,'llm',41,1,NULL,'','2026-12-17 15:59:24');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1441,'二级项目代码在哪里查','老师,在预算管理经办岗→指标管理→指标查询→二级项目编码里查哈[玫瑰]',0.8276,'llm',43,1,NULL,'','2026-12-17 15:59:26');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1442,'预算代码怎么查','老师,预算的二级项目编码在预算管理经办岗→指标管理→指标查询→二级项目编码里查哈[玫瑰]',0.9337,'llm',43,1,NULL,'','2026-12-17 15:59:28');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1443,'使用人可以填公用吗','老师,使用人可以填公用,管理人还是要具体到姓名哈[玫瑰]',0.6232,'llm',45,1,NULL,'','2026-12-17 15:59:40');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1444,'管理人填谁','管理人不能写公用,要具体到管理部门负责人的姓名,填一位负责人就行[玫瑰]',0.7039,'llm',44,1,NULL,'','2026-12-17 15:59:41');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1445,'低于1000元的需要入固定资产吗','老师,不一定哈。单价不到1000的看两点:耐用一年以上的大批同类物资要入固;或者单价600元以上、同批总价超2万元的大批同类物资也要入固。都不是的话可以不入固,补一份不入固说明就行[玫瑰]',0.8486,'llm',35,1,NULL,'','2026-12-17 15:59:45');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1446,'低于一千块要入固吗','老师,不一定哈。单价不到1000的看两点:耐用一年以上的大批同类物资要入固;或者单价600元以上、同批总价超2万元的大批同类物资也要入固。都不是的话可以不入固,补一份不入固说明就行[玫瑰]',0.817,'llm',35,1,NULL,'','2026-12-17 15:59:56');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1447,'什么情况要全额入固','政府投资项目、固投项目里的开办费,不管金额大小都要全额入固,不按1000元的标准看哈[玫瑰]',1.0,'llm',34,1,NULL,'','2026-12-17 16:00:00');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1448,'开办费要全额入固吗','老师,政府投资项目、固投项目里的开办费,不管金额大小都要全额入固,不按1000元的标准看哈[玫瑰]',1.0,'llm',34,1,NULL,'','2026-12-17 16:00:16');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1449,'容易坏的东西要入固吗','老师,容易损坏、使用年限不超过1年的,建议不入固哈[玫瑰]',0.8203,'llm',36,1,NULL,'','2026-12-17 16:00:18');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1450,'维修费要入固吗','老师,维修、更换配件一般是费用化,不作为固定资产入账哈[玫瑰]',0.8307,'llm',37,1,NULL,'','2026-12-17 16:00:31');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1451,'图书要不要入固','大批量买、纳入图书馆管理的图书建议入固,按批量入就行。入库要提供合同清单(总数量、总金额)、二级项目代码、使用人、使用部门、存放地点和验收日期[玫瑰]',0.8176,'llm',39,1,NULL,'','2026-12-17 16:00:36');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1452,'做折旧前需要先报账吗','老师,做折旧前要先确认本月固定资产已经报完账,报完账就可以安排折旧了[玫瑰]',0.75,'llm',52,1,NULL,'','2026-12-17 16:00:49');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1453,'资产月报几号前要报','老师,资产月报每月8号前完成报送哈,用当月资产负债表填就行[玫瑰]',0.7939,'llm',54,1,NULL,'','2026-12-17 16:00:52');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1454,'系统里怎么计提折旧','老师,系统里走:财务处理→资产折旧→计提折旧→选本月折旧月份→生成明细→下载折旧明细→折旧导出(资产折旧汇总通用版导出)→折旧打印(资产折旧通用版打印)。做之前先确认本月固定资产已经报完账哈[玫瑰]',1.0,'llm',53,1,NULL,'','2026-12-17 16:01:04');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1455,'年报要提供哪些材料','老师,年报要提供负债表、决算数据(决算报表、决算分析报告、决算填报说明)、房屋情况(办公用房、业务用房、其他用房面积,租赁还是政府配套用房等)、在建工程明细和销账明细、处置收益(如有),还有填表人联系电话[玫瑰]',0.7874,'llm',55,1,NULL,'','2026-12-17 16:01:06');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1456,'年报封面要签字吗','老师,封面签名或签章都可以,目前系统可以先用电子章[玫瑰]',0.7808,'llm',56,1,NULL,'','2026-12-17 16:01:07');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1457,'表11需要打印吗','老师,表11要打印的,空白表格也一样需要打印哈。填的时候在系统里核对,核查内容都完成的全部打勾选“是”,经办人签名就行[玫瑰]',0.8909,'llm',57,1,NULL,'','2026-12-17 16:01:11');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1458,'处置单要打印几份','打印3份PDF的处置单就行,单位申报意见那里签字盖章,意见写“同意”就可以,其他明细表不用一起打印[玫瑰]',0.8491,'llm',59,1,NULL,'','2026-12-17 16:01:21');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1459,'不入固需要写说明吗','要的老师,不入固一般都得补一份不入固说明,写明原因就行,比如单价没达标准、容易损坏不好管理这些[玫瑰]',0.8725,'llm',61,1,NULL,'','2026-12-17 16:01:23');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1460,'资产标签坏了怎么补打','老师,标签坏了我们这边安排补打,下次盘点或路过学校时带过去。麻烦把资产编码、存放地点和使用人发我一下[玫瑰]',0.8123,'llm',62,1,NULL,'','2026-12-17 16:01:27');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1461,'发票和合同清单不一致以哪个为准','老师,入库按合同清单录入哈;发票和合同清单不一致的话,建议先跟供应商确认一下[玫瑰]',0.7692,'llm',64,1,NULL,'','2026-12-17 16:01:35');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1462,'入库需要哪个密钥','入库录入用资产经办岗的密钥就行[玫瑰]',0.74,'llm',50,1,NULL,'','2026-12-17 16:01:39');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1463,'图书入库需要什么材料','老师,大批量买、纳入图书馆管理的图书建议按批量入固,入库要提供合同清单(总数量、总金额)、二级项目代码、使用人、使用部门、存放地点和验收日期哈[玫瑰]',0.7658,'llm',39,1,NULL,'','2026-12-17 16:01:42');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1464,'图书要不要入固定资产','大批量买、纳入图书馆管理的图书建议入固,按批量入就行。入库要提供合同清单(总数量、总金额)、二级项目代码、使用人、使用部门、存放地点、验收日期[玫瑰]',0.8086,'llm',39,1,NULL,'','2026-12-17 16:01:44');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1465,'年报和决算要什么资料','老师,年报要提供负债表、决算数据(决算报表、决算分析报告、决算填报说明)、房屋情况(办公用房、业务用房、其他用房面积,租赁还是政府配套用房等)、在建工程明细、销账明细、处置收益(如有),还有填表人联系电话[玫瑰]',0.5823,'llm',55,1,NULL,'','2026-12-17 16:01:49');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1466,'新买的电脑需要入固定资产吗','老师,电脑单价1000元以上、能用一年以上的就要入固哈[玫瑰]',1.0,'llm',33,1,NULL,'','2026-12-17 16:01:55');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1467,'资产分类和资产门类怎么区分','老师,资产门类是粗的那层,就是资产一级分类;资产分类是细的那层,要填末级分类,也就是资产分类名称对应的分类编码哈[玫瑰]',0.7762,'llm',73,1,NULL,'','2026-12-17 16:01:56');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1468,'资产分类填哪一列','老师,资产分类要填末级分类,也就是资产分类名称对应的分类编码;资产门类是粗的那层一级分类,别填错了[玫瑰]',0.7459,'llm',73,1,NULL,'','2026-12-17 16:02:18');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1469,'要用哪个盾看','老师,看您要办哪件事:入库录入用资产经办岗的密钥;导出折旧明细、导出处置销账单、变动单审核用审核岗的UKey;资产月报经办岗、审核岗都能用[玫瑰]',1.0,'llm',50,1,NULL,'','2026-12-17 16:02:19');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1470,'导出折旧明细用哪个密钥','老师,导出折旧明细用审核岗的UKey哈[玫瑰]',0.6927,'llm',50,1,NULL,'','2026-12-17 16:02:21');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1471,'导销账单用经办岗还是审核岗','老师,导出处置销账单用审核岗的UKey哈[玫瑰]',0.6274,'llm',50,1,NULL,'','2026-12-17 16:02:24');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1472,'月报用哪个密钥','老师,资产月报经办岗、审核岗的密钥都能用哈[玫瑰]',1.0,'llm',50,1,NULL,'','2026-12-17 16:02:26');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1473,'入固标准是什么','老师,一般是单价1000元以上、能用一年以上的入固;没到1000的,如果是耐用一年以上的大批同类物资,或者单价600元以上、同批总价超2万的大批同类物资,也要入固[玫瑰]',0.7109,'llm',33,1,NULL,'','2026-12-17 16:02:27');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1474,'单价低于1000的需要入固定资产吗','老师,不一定哈。单价不到1000的,如果是耐用一年以上的大批同类物资,或者单价600元以上、同批总价超2万元的大批同类物资,也要入固;都不是的话可以不入固,补一份不入固说明就行[玫瑰]',0.8873,'llm',35,1,NULL,'','2026-12-17 16:02:28');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1475,'单价900、一批总价3万,要入固吗','老师,这批要入固的,单价600元以上、同批总价超过2万元的大批同类物资就得入固[玫瑰]',0.5262,'llm',35,1,NULL,'','2026-12-17 16:02:30');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1476,'全额入固的耗材要一起入吗','要入的老师,全额入固的项目(政府投资项目、固投项目开办费)清单里的耗材、辅材都一起入固,不单独剔出来[玫瑰]',0.7844,'llm',75,1,NULL,'','2026-12-17 16:02:31');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1477,'固投项目的辅材要不要入固','老师,固投项目里的辅材要一起入固,不单独剔出来哈[玫瑰]',0.9528,'llm',75,1,NULL,'','2026-12-17 16:02:34');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1478,'你们公司什么时候放假','',0,'silent_irrelevant',NULL,0,NULL,'','2026-12-17 16:02:34');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1479,'帮我订一束花送到学校','',0,'silent_irrelevant',NULL,0,NULL,'','2026-12-17 16:02:34');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1480,'这个学校一共有多少个老师','',0,'silent_irrelevant',NULL,0,NULL,'','2026-12-17 16:02:34');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1481,'我们校长今天不在,明天能来吗','',0,'silent',NULL,0,206,'','2026-12-17 16:02:34');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1482,'打印机是什么牌子的','',0.2758,'fallback',NULL,0,207,'','2026-12-17 16:02:35');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1483,'食堂的厨师今天请假了','',0,'silent_irrelevant',NULL,0,NULL,'','2026-12-17 16:02:35');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1484,'能不能开发票抬头改一下','',0.1836,'fallback',NULL,0,208,'','2026-12-17 16:02:35');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1485,'入库需要提供什么资料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期,品牌型号也要提供哈[玫瑰]',0.788,'llm',41,1,NULL,'','2026-12-17 16:02:37');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1486,'入库需要提供什么资料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期,品牌型号也要提供哈[玫瑰]',0.788,'llm',41,1,NULL,'','2026-12-17 16:02:44');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1487,'入库需要提供什么资料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期,品牌型号也要提供哈[玫瑰]',0.788,'llm',41,1,NULL,'','2026-12-17 16:02:46');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1488,'入库需要提供什么资料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期,品牌型号也要提供哈[玫瑰]',0.788,'llm',41,1,NULL,'','2026-12-17 16:02:47');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1489,'入库需要提供什么资料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期,品牌型号也要提供哈[玫瑰]',0.788,'llm',41,1,NULL,'','2026-12-17 16:02:50');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1490,'入库要提供哪些资料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期,品牌型号也要提供哈[玫瑰]',0.7492,'llm',41,1,NULL,'','2026-12-17 16:02:57');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1491,'入库要提供哪些资料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期,品牌型号也要提供哈[玫瑰]',0.7492,'llm',41,1,NULL,'','2026-12-17 16:03:01');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1492,'入库要提供哪些资料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期,品牌型号也要提供哈[玫瑰]',0.7492,'llm',41,1,NULL,'','2026-12-17 16:03:02');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1493,'入库要提供哪些资料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期,品牌型号也要提供哈[玫瑰]',0.7492,'llm',41,1,NULL,'','2026-12-17 16:03:06');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1494,'入库要提供哪些资料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期,品牌型号也要提供哈[玫瑰]',0.7492,'llm',41,1,NULL,'','2026-12-17 16:03:08');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1495,'资产入库需要什么材料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期[玫瑰]',0.8134,'llm',41,1,NULL,'','2026-12-17 16:03:12');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1496,'资产入库需要什么材料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期哈[玫瑰]',0.8134,'llm',41,1,NULL,'','2026-12-17 16:03:15');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1497,'资产入库需要什么材料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期哈[玫瑰]',0.8134,'llm',41,1,NULL,'','2026-12-17 16:03:17');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1498,'资产入库需要什么材料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期[玫瑰]',0.8134,'llm',41,1,NULL,'','2026-12-17 16:03:19');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1499,'资产入库需要什么材料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期哈[玫瑰]',0.8134,'llm',41,1,NULL,'','2026-12-17 16:03:21');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1500,'全额入固是什么意思','就是政府投资项目、固投项目里的开办费,不管金额大小都全额入固,不按1000元的标准看。清单里的耗材、辅材也一起入固,不单独剔出来[玫瑰]',0.7898,'llm',34,1,NULL,'127.0.0.1','2026-12-17 16:04:05');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1501,'入库需要提供什么资料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期,品牌型号也要提供哈[玫瑰]',0.788,'llm',41,1,NULL,'127.0.0.1','2026-12-17 16:04:07');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1502,'二级项目代码在哪里查','老师,在预算管理经办岗→指标管理→指标查询→二级项目编码里查就行[玫瑰]',0.8276,'llm',43,1,NULL,'127.0.0.1','2026-12-17 16:04:09');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1503,'使用人可以填公用吗','老师,使用人可以填公用,管理人还是要具体到姓名哈[玫瑰]',0.6232,'llm',45,1,NULL,'127.0.0.1','2026-12-17 16:04:10');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1504,'做折旧前需要先报账吗','老师,要的,做折旧前得先确认本月固定资产已经报完账,报完账就可以安排折旧了[玫瑰]',0.75,'llm',52,1,NULL,'127.0.0.1','2026-12-17 16:04:12');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1505,'资产月报几号前要报','老师,资产月报每月8号前要完成报送哈[玫瑰]',0.7939,'llm',54,1,NULL,'127.0.0.1','2026-12-17 16:04:16');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1506,'表11需要打印吗','老师,表11也要打印的,空白表格一样需要。填的时候在系统里核对,核查内容都完成的全部打勾选“是”,经办人签名就行[玫瑰]',0.8909,'llm',57,1,NULL,'127.0.0.1','2026-12-17 16:04:18');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1507,'不纳入固定资产管理要写说明吗','要的,不入固一般得补一份不入固说明,写明原因,比如单价没达标准、容易损坏不好管理这些就行[玫瑰]',0.9651,'llm',61,1,NULL,'127.0.0.1','2026-12-17 16:04:22');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1508,'期初余额和年末结转的差异怎么处理','',0.1218,'fallback',NULL,0,209,'127.0.0.1','2026-12-17 16:04:23');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1509,'我们学校能不能明天派人来做折旧','',0,'silent',NULL,0,210,'127.0.0.1','2026-12-17 16:04:23');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1510,'改好了吗','',0,'silent',NULL,0,211,'127.0.0.1','2026-12-17 16:04:23');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1511,'老师辛苦了','',0,'silent_irrelevant',NULL,0,NULL,'127.0.0.1','2026-12-17 16:04:23');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1512,'能不能明天下午过来做折旧','',0,'silent',NULL,0,212,'127.0.0.1','2026-12-17 16:04:23');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1513,'入库单一直没给我,我要投诉','',0,'silent',NULL,0,213,'127.0.0.1','2026-12-17 16:04:24');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1514,'老师辛苦了','',0,'silent_irrelevant',NULL,0,NULL,'127.0.0.1','2026-12-17 16:04:24');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1515,'收到,谢谢','',0,'silent_irrelevant',NULL,0,NULL,'127.0.0.1','2026-12-17 16:04:24');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1516,'今天天气不错','',0,'silent_irrelevant',NULL,0,NULL,'127.0.0.1','2026-12-17 16:04:24');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1517,'标签坏了怎么办','老师,标签坏了的我们这边安排补打,下次盘点或路过学校的时候带过去[玫瑰]',0.6129,'llm',62,1,NULL,'127.0.0.1','2026-12-17 16:04:25');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1518,'我们学校那台洗碗机要不要入固','',0.3866,'fallback',NULL,0,204,'127.0.0.1','2026-12-17 16:04:26');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1519,'食堂排烟管道算房屋还是设备','',0.1038,'fallback',NULL,0,214,'127.0.0.1','2026-12-17 16:04:26');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1520,'食堂排烟管道算房屋还是设备','老师,排烟管道属于房屋附属设施,随房屋一起入固哈[玫瑰]',0.9151,'llm',86,1,NULL,'127.0.0.1','2026-12-17 16:04:28');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1521,'学校的旗杆算固定资产吗','',0,'silent',NULL,0,215,'127.0.0.1','2026-12-17 16:04:28');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1522,'入库需要提供什么资料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期,品牌型号也要提供哈[玫瑰]',0.788,'llm',41,1,NULL,'127.0.0.1','2026-12-17 16:48:21');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1523,'入库需要什么资料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期,品牌型号也要提供哈[玫瑰]',0.6225,'llm',41,1,NULL,'127.0.0.1','2026-12-17 16:48:39');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1524,'资料','',0,'silent_irrelevant',NULL,0,NULL,'127.0.0.1','2026-12-17 16:48:46');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1525,'全额入固吗','老师,政府投资项目、固投项目里的开办费,不管金额大小都要全额入固,不按1000元的标准看[玫瑰]',0.8229,'llm',34,1,NULL,'127.0.0.1','2026-12-17 16:55:52');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1526,'怎么批量导入','',0,'silent_irrelevant',NULL,0,NULL,'127.0.0.1','2026-12-17 17:37:08');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1527,'怎么批量导入','',0,'silent_irrelevant',NULL,0,NULL,'127.0.0.1','2026-12-17 17:37:16');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1528,'怎么批量导入','',0,'silent_irrelevant',NULL,0,NULL,'127.0.0.1','2026-12-17 17:37:18');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1529,'怎么批量导入','',0,'silent_irrelevant',NULL,0,NULL,'127.0.0.1','2026-12-17 17:37:18');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1530,'怎么批量导入','',0,'silent_irrelevant',NULL,0,NULL,'127.0.0.1','2026-12-17 17:37:18');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1531,'入库需要提供什么资料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期,品牌型号也要提供哈[玫瑰]',0.788,'llm',41,1,NULL,'127.0.0.1','2026-12-17 17:38:06');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1532,'入库需要提供什么资料','老师,入库要提供合同清单(或发票/送货单),还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期,品牌型号也要提供哈[玫瑰]',0.788,'llm',41,1,NULL,'127.0.0.1','2026-12-17 17:38:15');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1533,'入库需要提供什么资料','入库要提供合同清单（或发票/送货单），还有预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期。',1.0,'kb',41,1,NULL,'127.0.0.1','2026-12-18 08:57:17');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1534,'老师辛苦了,谢谢','',0,'silent_chitchat',NULL,0,NULL,'127.0.0.1','2026-12-18 08:57:18');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1535,'改好了吗','',0,'silent_transactional',NULL,0,216,'127.0.0.1','2026-12-18 08:57:18');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1540,'二级项目代码在哪里查','二级项目代码就是预算经费的二级项目编码，在预算管理经办岗→指标管理→指标查询→二级项目编码里查。',1.0,'kb',43,1,NULL,'127.0.0.1','2026-12-18 09:02:46');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1541,'入库单一般什么时候能看到','入库单整理好会发群里；着急的话我这边帮您联系工程师加急处理。',1.0,'kb',51,1,NULL,'127.0.0.1','2026-12-18 09:03:19');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1542,'折旧条件','做折旧前要先确认本月固定资产已经报完账，报完账就可以安排折旧了。折旧时间按取得时间计提。',1.0,'kb',52,1,NULL,'127.0.0.1','2026-12-18 09:03:46');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1543,'怎么销账','处置单审核通过后，等折旧做到当月办结，在资产入账→处置销账里导出销账单，再交给财务销账。',1.0,'kb',60,1,NULL,'127.0.0.1','2026-12-18 09:04:18');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1544,'怎么批量导入','先在单位管理里新增使用人、使用部门和存放地点（存放地点要先导入存放地点模板），再导入入库模板。系统里用资产经办岗登录，按资产录入→批量导入→上传模板→转成卡片→资产入库→获取卡片信息→保存，最后打印入库单。',1.0,'kb',42,1,NULL,'127.0.0.1','2026-12-18 09:04:35');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1545,'什么公司','',0,'silent_chitchat',NULL,0,NULL,'127.0.0.1','2026-12-18 09:29:34');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1546,'办业务我找谁','',0,'silent_transactional',NULL,0,217,'127.0.0.1','2026-12-18 09:30:59');
INSERT INTO ask_log(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES(1547,'报表怎么填呀','1111',1.0,'kb',89,1,NULL,'127.0.0.1','2026-12-18 09:32:07');
