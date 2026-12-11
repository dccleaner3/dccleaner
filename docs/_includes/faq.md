{% if include.collapsed %}
<details class="faq">
<summary>질문 {{ page.faq.size }}개 펼쳐 보기</summary>
{%- for item in page.faq %}
<h3>{{ item.q | markdownify | remove: '<p>' | remove: '</p>' | strip }}</h3>
{{ item.a | markdownify | strip }}
{%- endfor %}
</details>
{% else %}
{% for item in page.faq %}
### {{ item.q }}

{{ item.a }}
{% endfor %}
{% endif %}
