# Oracle dialect workload (workstream F). Text before the caret, written for this project from facts in docs.oracle.com.
# Not run on any Oracle server: documentation only.
== hierarchy
table hr.employees employee_id last_name salary manager_id department_id hire_date
table hr.staging employee_id last_name salary
?ONE_OF connect|connect~by select employee_id, last_name from hr.employees WHERE salary > 0 CONN
?ONE_OF connect|connect~by select employee_id, last_name from hr.employees conn
?ONE_OF start|start~with select employee_id, last_name from hr.employees star
?ONE_OF with select employee_id, last_name from hr.employees START WI
?ONE_OF by select employee_id, last_name from hr.employees CONNECT B
?ONE_OF prior select employee_id, last_name from hr.employees CONNECT BY PRI
?ONE_OF nocycle select employee_id, last_name from hr.employees CONNECT BY NOCY
?ONE_OF siblings|siblings~by select employee_id, last_name from hr.employees CONNECT BY PRIOR employee_id = manager_id ORDER SIB
== limit
table hr.employees employee_id last_name salary manager_id department_id hire_date
table hr.staging employee_id last_name salary
?ONE_OF fetch|fetch~first select employee_id, last_name from hr.employees ORDER BY salary DESC FET
?ONE_OF first select employee_id, last_name from hr.employees ORDER BY salary FETCH FI
?ONE_OF next select employee_id, last_name from hr.employees OFFSET 5 ROWS FETCH NE
?ONE_OF rows|rows~only|rows~with~ties select employee_id, last_name from hr.employees FETCH FIRST 10 RO
?ONE_OF only select employee_id, last_name from hr.employees FETCH FIRST 10 ROWS ON
?ONE_OF with|with~ties select employee_id, last_name from hr.employees ORDER BY salary FETCH FIRST 10 ROWS WI
?ONE_OF minus select employee_id, last_name from hr.employees MINU
== merge
table hr.employees employee_id last_name salary manager_id department_id hire_date
table hr.staging employee_id last_name salary
?ONE_OF merge MERG
?ONE_OF into MERGE IN
?ONE_OF using MERGE INTO hr.employees t USI
?ONE_OF on MERGE INTO hr.employees t USING hr.staging s O
?ONE_OF when MERGE INTO hr.employees t USING hr.staging s ON (t.employee_id = s.employee_id) WH
?ONE_OF matched MERGE INTO hr.employees t USING hr.staging s ON (t.employee_id = s.employee_id) WHEN MAT
?ONE_OF then MERGE INTO hr.employees t USING hr.staging s ON (t.employee_id = s.employee_id) WHEN MATCHED TH
?ONE_OF update|update~set MERGE INTO hr.employees t USING hr.staging s ON (t.employee_id = s.employee_id) WHEN MATCHED THEN UPD
?ONE_OF set MERGE INTO hr.employees t USING hr.staging s ON (t.employee_id = s.employee_id) WHEN MATCHED THEN UPDATE SE
?ONE_OF not|not~matched MERGE INTO hr.employees t USING hr.staging s ON (t.employee_id = s.employee_id) WHEN NO
?ONE_OF insert MERGE INTO hr.employees t USING hr.staging s ON (t.employee_id = s.employee_id) WHEN NOT MATCHED THEN INS
?ONE_OF values MERGE INTO hr.employees t USING hr.staging s ON (t.employee_id = s.employee_id) WHEN NOT MATCHED THEN INSERT (employee_id) VAL
== functions
table hr.employees employee_id last_name salary manager_id department_id hire_date
table hr.staging employee_id last_name salary
?ONE_OF nvl( SELECT nv
?ONE_OF nvl2( SELECT last_name, nvl
?ONE_OF decode( SELECT deco
?ONE_OF to_char( SELECT to_c
?ONE_OF to_date( SELECT employee_id FROM hr.employees WHERE hire_date > to_d
?ONE_OF listagg( SELECT department_id, lista
?ONE_OF substr( SELECT subs
?ONE_OF instr( SELECT inst
?ONE_OF add_months( SELECT add_m
?ONE_OF months_between( SELECT month
?ONE_OF regexp_substr( SELECT regexp_s
?ONE_OF sys_context( SELECT sys_c
?ONE_OF trunc( SELECT trun
== analytic
table hr.employees employee_id last_name salary manager_id department_id hire_date
table hr.staging employee_id last_name salary
?ONE_OF over|over~( SELECT row_number() ov
?ONE_OF within|within~group|within~group~( SELECT listagg(last_name, ',') WIT
?ONE_OF group SELECT listagg(last_name, ',') WITHIN GR
?ONE_OF over|over~( SELECT last_name, ratio_to_report(salary) ov
?ONE_OF keep|keep~( SELECT max(salary) KE
?ONE_OF partition SELECT sum(salary) OVER (PART
== values
table hr.employees employee_id last_name salary manager_id department_id hire_date
table hr.staging employee_id last_name salary
?ONE_OF sysdate SELECT employee_id FROM hr.employees WHERE hire_date < sysd
?ONE_OF systimestamp SELECT systi
?ONE_OF rownum SELECT employee_id FROM hr.employees WHERE rown
?ONE_OF level SELECT employee_id, lev
