import { PosterImage } from '../discovery/PosterImage'
import type { MovieCastDto } from '../../types'

export interface CastCarouselProps {
  cast: readonly MovieCastDto[]
}

export function CastCarousel({ cast }: CastCarouselProps) {
  if (!cast || cast.length === 0) {
    return null
  }

  return (
    <section aria-label="Cast and Crew" className="space-y-3">
      <h2 className="text-lg font-bold text-text-primary">Cast &amp; Crew</h2>
      <div className="flex gap-4 overflow-x-auto pb-2">
        {cast.map((member) => (
          <div
            key={member.id}
            className="flex w-28 shrink-0 flex-col items-center text-center"
          >
            <PosterImage
              src={member.photoUrl}
              title={member.personName}
              alt={member.personName}
              aspect="avatar"
              className="h-20 w-20"
            />
            <p className="mt-2 line-clamp-2 text-xs font-semibold text-text-primary">
              {member.personName}
            </p>
            <p className="line-clamp-1 text-[11px] text-text-secondary">
              {member.characterName || member.roleType}
            </p>
          </div>
        ))}
      </div>
    </section>
  )
}
