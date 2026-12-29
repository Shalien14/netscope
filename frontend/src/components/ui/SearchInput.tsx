import { useId } from 'react'
import { Search } from 'lucide-react'

export function SearchInput({
  label,
  value,
  onChange,
  placeholder,
}: {
  label: string
  value: string
  onChange: (value: string) => void
  placeholder?: string
}) {
  const id = useId()
  return (
    <div className="filter-control search-control">
      <label className="filter-label" htmlFor={id}>{label}</label>
      <div className="search-field">
        <Search size={14} aria-hidden="true" />
        <input
          id={id}
          type="search"
          value={value}
          placeholder={placeholder}
          onChange={(event) => onChange(event.target.value)}
        />
      </div>
    </div>
  )
}
